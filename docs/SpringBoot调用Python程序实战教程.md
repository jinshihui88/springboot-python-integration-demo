# Spring Boot 调用 Python 程序：三种方式从零落地（附可运行项目）

做 Java 后端时，经常会遇到这类需求：算法团队用 Python 写好了模型或数据分析脚本，业务系统要用 Spring Boot 去调用它。

「Spring Boot 怎么调 Python」这个问题，答案不止一种。选错了，轻则性能差、运维累，重则线上任务重复执行、线程被拖死。

这篇文章不讲概念罗列，而是**从零搭一个真实可运行的工程**，把最常用的三种方式全部跑通，并把我搭建过程中踩到的 6 个真实问题完整记录下来。

最终产出：

- 一个可运行的 Spring Boot + Python 项目（Java 17 + Spring Boot 3.5.16 + Python 3.15）
- 三种集成方式：进程调用、HTTP 服务、异步任务
- 27 个自动化测试用例，全部通过
- 一个端到端冒烟脚本，一条命令验证全部链路

---

## 一、先想清楚：Spring Boot 为什么不能直接「调」Python

Spring Boot 跑在 JVM 上，JVM 无法像加载 Java 类那样直接加载 CPython 的包。所以跨语言协作只有三条路：

1. **进程级**：Java 启动一个操作系统进程去跑 Python，用标准输入输出或文件交换数据。
2. **服务级**：Python 独立部署成 HTTP/gRPC 服务，Java 作为客户端调用。
3. **异步/运行时级**：把任务投递到队列，由 Python Worker 消费；或者用 GraalPy、JEP 把 Python 运行时嵌进 JVM。

一句话结论：**如果 Python 侧依赖 pandas、NumPy、PyTorch 这类生态，优先选独立服务或异步 Worker**。嵌入 JVM 看似少一个服务，但运行时、依赖、故障隔离都会变复杂。

## 二、七种方式怎么选

| 方式 | 适用场景 | 接入成本 | 隔离性 | 结论 |
| --- | --- | --- | --- | --- |
| ProcessBuilder 进程 | 简单脚本、低频调用 | 低 | 中 | 简单脚本首选 |
| HTTP / REST | Python 独立服务、AI 接口 | 低-中 | 高 | **大多数项目首选** |
| gRPC | 内部高频、强类型契约 | 中-高 | 高 | 有高频诉求再上 |
| 消息队列 + Worker | 长耗时、批量任务 | 中 | 高 | **长任务首选** |
| GraalPy / JEP | 必须跑在 JVM 进程内 | 高 | 较低 | 特殊需求，需评估 |
| Py4J | Python 需要回调 Java 对象 | 中 | 中 | 双向互操作 |
| 文件 / 数据库交换 | 大文件、离线批处理 | 低-中 | 高 | 常与队列组合 |

本文落地其中三种：**ProcessBuilder、HTTP/REST、异步任务**。这三种覆盖了绝大多数业务场景；gRPC、GraalPy、Py4J、Jython 在原始选型文档里只有概念示意，落地成本高、依赖重，本次不做实现，文末会说明后续如何扩展。

## 三、项目结构

```
springboot-python-integration-demo
├── backend/                     Spring Boot 工程
│   └── src/main/java/com/example/pyintegration
│       ├── common/              统一响应、requestId 过滤器
│       ├── config/              Python 配置、RestClient、任务线程池
│       ├── controller/          三种方式的 REST 接口
│       ├── dto/                 请求与响应对象
│       ├── exception/           异常分类与全局异常处理
│       ├── model/               任务状态、任务记录
│       ├── repository/          任务存储（内存实现，可换数据库）
│       └── service/             进程调用、HTTP 调用、任务调度
├── python/
│   ├── scripts/                 方式一脚本：calculate.py、analyze.py
│   ├── api/app.py               方式二服务：FastAPI
│   └── requirements.txt         锁定的依赖版本
├── tools/                       启动脚本、冒烟测试脚本
└── docs/                        本教程
```

## 四、环境准备

本次实测环境（版本都经过实际验证）：

| 组件 | 版本 |
| --- | --- |
| JDK | 17.0.12 |
| Maven | 3.9.3 |
| Spring Boot | 3.5.16（Spring Framework 6.2.19） |
| Python | 3.15.1 |
| FastAPI / Uvicorn / Pydantic | 0.165.2 / 0.56.0 / 2.14.4 |

依赖只有三个，非常干净：

```xml
<dependencies>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-web</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-validation</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-test</artifactId>
        <scope>test</scope>
    </dependency>
</dependencies>
```

关键配置（`application.yml`）：

```yaml
python:
  # Python 解释器必须使用绝对路径，不要依赖 PATH
  executable: ${PYTHON_EXECUTABLE:C:/Python315/python.exe}
  # 脚本目录：相对路径会依次按「工作目录 → jar 所在目录」解析
  scripts-dir: ${PYTHON_SCRIPTS_DIR:../python/scripts}
  process:
    timeout: 30s
  service:
    base-url: ${PYTHON_SERVICE_BASE_URL:http://127.0.0.1:8000}
    connect-timeout: 2s
    read-timeout: 15s
  task:
    core-pool-size: 2
    max-pool-size: 4
    queue-capacity: 100
    max-attempts: 3
    retry-backoff: 200ms
```

---

## 五、方式一：ProcessBuilder 调用本地 Python 脚本

### 5.1 先约定接口，再写代码

进程调用的坑几乎都出在「数据怎么传、错误怎么报」。我定的约定是：

- 请求 JSON 走**标准输入**，不用命令行参数（Windows 命令行有长度限制，也更容易出注入问题）
- 脚本**标准输出只写结果 JSON**，调试日志全部写标准错误
- 退出码：`0` 成功，`2` 业务错误，其他为未预期异常
- Java 侧强制设置 `PYTHONIOENCODING=utf-8`、`PYTHONUTF8=1`，避免 Windows 默认编码把中文输出搞乱

Python 脚本 `calculate.py`：

```python
#!/usr/bin/env python3
# -*- coding: utf-8 -*-
import json
import sys

SUPPORTED_OPERATIONS = ("add", "subtract", "multiply", "divide")


def log(message: str) -> None:
    print(f"[calculate] {message}", file=sys.stderr, flush=True)


def calculate(data: dict) -> dict:
    for field in ("a", "b", "operation"):
        if field not in data:
            raise ValueError(f"缺少字段: {field}")

    a = float(data["a"])
    b = float(data["b"])
    operation = str(data["operation"]).lower()

    if operation not in SUPPORTED_OPERATIONS:
        raise ValueError(f"不支持的运算类型: {operation}")

    if operation == "add":
        result = a + b
    elif operation == "subtract":
        result = a - b
    elif operation == "multiply":
        result = a * b
    else:
        if b == 0:
            raise ValueError("除数不能为 0")
        result = a / b

    return {"status": "success", "result": result}


def main() -> int:
    raw = sys.stdin.read().lstrip("\ufeff")  # 兼容带 BOM 的输入
    if not raw.strip():
        print(json.dumps({"status": "error", "message": "请求体为空"}, ensure_ascii=False))
        return 2

    try:
        data = json.loads(raw)
    except json.JSONDecodeError as exc:
        print(json.dumps({"status": "error", "message": f"JSON 解析失败: {exc}"}, ensure_ascii=False))
        return 2

    if not isinstance(data, dict):
        print(json.dumps({"status": "error", "message": "请求体必须是 JSON 对象"}, ensure_ascii=False))
        return 2

    log(f"收到请求: operation={data.get('operation')}")

    try:
        response = calculate(data)
    except (TypeError, ValueError) as exc:
        log(f"业务错误: {exc}")
        print(json.dumps({"status": "error", "message": str(exc)}, ensure_ascii=False))
        return 2

    print(json.dumps(response, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
```

### 5.2 Java 侧核心实现

`PythonProcessService` 是整个方式一的核心，完整逻辑如下：

```java
public JsonNode execute(String scriptName, JsonNode payload, Duration timeout) {
    Path script = scriptResolver.resolve(scriptName);
    Path executable = Paths.get(properties.getExecutable());
    if (!Files.isRegularFile(executable)) {
        throw new PythonCallException(PythonErrorCode.SCRIPT_ERROR, false,
                "Python 解释器不存在: " + executable + "，请检查 python.executable 配置");
    }

    String requestJson = (payload == null || payload.isNull()) ? "{}" : payload.toString();
    Duration effectiveTimeout = timeout != null ? timeout : properties.getProcess().getTimeout();

    ProcessBuilder builder = new ProcessBuilder(executable.toString(), "-u", script.toString());
    builder.directory(script.getParent().toFile());
    builder.redirectErrorStream(false);
    builder.environment().put("PYTHONIOENCODING", "utf-8");
    builder.environment().put("PYTHONUTF8", "1");

    long startNanos = System.nanoTime();
    Process process = null;
    ExecutorService ioPool = Executors.newFixedThreadPool(3, new IoThreadFactory());
    try {
        process = builder.start();
        final Process running = process;

        // 三个 IO 任务并发执行，避免子进程因管道缓冲区写满而阻塞
        Future<StreamContent> stdoutFuture = ioPool.submit(() -> read(running.getInputStream()));
        Future<StreamContent> stderrFuture = ioPool.submit(() -> read(running.getErrorStream()));
        ioPool.submit(() -> write(running.getOutputStream(), requestJson));

        boolean exited = process.waitFor(effectiveTimeout.toMillis(), TimeUnit.MILLISECONDS);
        if (!exited) {
            destroy(process);
            // 超时默认不重试：长任务可能已产生部分副作用
            throw new PythonCallException(PythonErrorCode.TIMEOUT, false,
                    "Python 脚本执行超时（超过 " + effectiveTimeout.toSeconds() + " 秒）: " + script.getFileName());
        }

        StreamContent stdout = await(stdoutFuture);
        StreamContent stderr = await(stderrFuture);
        int exitCode = process.exitValue();
        long costMs = (System.nanoTime() - startNanos) / 1_000_000;
        log.info("Python 脚本执行完成: script={}, exitCode={}, costMs={}", script.getFileName(), exitCode, costMs);

        return interpret(exitCode, stdout, stderr, script);
    } catch (InterruptedException ex) {
        destroy(process);
        Thread.currentThread().interrupt();
        throw new PythonCallException(PythonErrorCode.INTERRUPTED, false, "Python 调用被中断", ex);
    } catch (IOException ex) {
        throw new PythonCallException(PythonErrorCode.SCRIPT_ERROR, false,
                "启动 Python 进程失败: " + ex.getMessage(), ex);
    } finally {
        ioPool.shutdownNow();
        if (process != null && process.isAlive()) {
            destroy(process);
        }
    }
}
```

### 5.3 五个必须处理的问题

1. **stdout / stderr 必须并发消费**。只读 stdout 不读 stderr，子进程写满错误管道缓冲区后会直接卡死。上面用了 3 个 IO 线程（读 stdout、读 stderr、写 stdin）。
2. **必须设置超时并强制结束进程**。超时后调用 `destroyForcibly()`，并且连同子进程派生的子孙进程一起结束。
3. **输出要有上限**。读取时限制 8 MB，超出后继续读但不累积，防止异常脚本撑爆 JVM 内存。
4. **错误要分类**。退出码非 0 时，如果 stdout 是 `{"status":"error","message":...}`，说明是业务错误（返回 400）；否则是脚本崩溃（返回 502）。
5. **脚本名要做白名单校验**。只允许 `[A-Za-z0-9_-]+\.py`，并校验解析后的路径仍在脚本目录内，杜绝目录穿越。

脚本路径解析单独封装成 `ScriptPathResolver`，同时负责「相对路径到底相对谁」的问题，后面踩坑部分会详细讲。

### 5.4 实测结果

正常调用：

```json
POST /api/process/calculate  {"a":1,"b":2,"operation":"add"}
HTTP 200
{
  "code": 0,
  "message": "success",
  "data": { "status": "success", "result": 3.0 },
  "requestId": "1eb51fd0d64e46f3af9f9cc6c849a394"
}
```

除数为 0（Python 返回业务错误，Java 映射为 400）：

```json
POST /api/process/calculate  {"a":1,"b":0,"operation":"divide"}
HTTP 400
{ "code": 400, "message": "除数不能为 0" }
```

非法运算类型（Java 侧参数校验直接拦截，连进程都不启动）：

```json
POST /api/process/calculate  {"a":1,"b":2,"operation":"pow"}
HTTP 400
{ "code": 400, "message": "operation: operation 仅支持 add、subtract、multiply、divide" }
```

---

## 六、方式二：HTTP / REST 调用 Python 服务

### 6.1 Python 侧：FastAPI

`python/api/app.py` 提供三个接口：健康检查、四则运算、模型预测。

```python
from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field
from typing import List
import math
import time

app = FastAPI(title="Python Calculation API", version="1.0.0")


class CalculateRequest(BaseModel):
    a: float
    b: float
    operation: str


class PredictRequest(BaseModel):
    features: List[float] = Field(..., min_length=1, max_length=100)
    delayMs: int = Field(0, ge=0, le=60000)


@app.get("/health")
def health() -> dict:
    return {"status": "UP", "service": "python-calculation-api", "modelCode": "risk-model-v1"}


@app.post("/api/calculate")
def calculate(request: CalculateRequest) -> dict:
    operation = request.operation.lower()
    if operation not in ("add", "subtract", "multiply", "divide"):
        raise HTTPException(status_code=400, detail=f"不支持的运算类型: {request.operation}")
    if operation == "add":
        result = request.a + request.b
    elif operation == "subtract":
        result = request.a - request.b
    elif operation == "multiply":
        result = request.a * request.b
    else:
        if request.b == 0:
            raise HTTPException(status_code=400, detail="除数不能为 0")
        result = request.a / request.b
    return {"status": "success", "result": result}
```

模型预测接口用「线性加权 + Sigmoid」这个确定性计算代替真实模型，实际项目里换成模型推理即可。`delayMs` 用于模拟耗时，方便观察异步任务的状态流转。

### 6.2 Java 侧：RestClient + 超时

Spring Framework 6.1 提供了 `RestClient`，比 `RestTemplate` 更现代，Spring Framework 7 已将 `RestTemplate` 标记为弃用。**必须显式设置超时**，否则 Python 服务卡住会一直占用 Tomcat 线程。

```java
@Bean
public RestClient pythonRestClient(RestClient.Builder builder, PythonProperties properties) {
    PythonProperties.Service service = properties.getService();

    SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
    requestFactory.setConnectTimeout(service.getConnectTimeout());
    requestFactory.setReadTimeout(service.getReadTimeout());

    return builder
            .baseUrl(service.getBaseUrl())
            .requestFactory(requestFactory)
            .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
            .build();
}
```

### 6.3 错误映射：把 Python 的失败翻译成 Java 的语义

这是方式二最容易被忽略的部分。`PythonHttpService` 把异常分成四类：

| Python 侧情况 | 错误码 | 是否重试 | 返回给客户端 |
| --- | --- | --- | --- |
| 4xx（参数问题） | REMOTE_ERROR | 否 | 透传状态码 + detail |
| 5xx（服务端故障） | REMOTE_ERROR | 是 | 透传状态码 + detail |
| 连接被拒 / 服务未启动 | SERVICE_UNAVAILABLE | 是 | 503 |
| 读取超时 | TIMEOUT | 否 | 504 |

```java
} catch (HttpClientErrorException ex) {
    // 4xx：参数问题，不重试
    throw new PythonCallException(PythonErrorCode.REMOTE_ERROR, false,
            "Python 服务返回参数错误: " + extractDetail(ex), ex.getStatusCode().value(), ex);
} catch (HttpServerErrorException ex) {
    // 5xx：服务端临时故障，可重试
    throw new PythonCallException(PythonErrorCode.REMOTE_ERROR, true,
            "Python 服务内部错误: " + extractDetail(ex), ex.getStatusCode().value(), ex);
} catch (ResourceAccessException ex) {
    throw unavailable(ex);
}
```

注意 `extractDetail` 只取 FastAPI 返回的 `detail` 字段，**不会把完整响应体、Python Traceback 或服务器路径抛给客户端**。

### 6.4 实测结果

正常调用与预测：

```json
POST /api/http/calculate  {"a":3,"b":4,"operation":"multiply"}
HTTP 200
{ "code": 0, "data": { "status": "success", "result": 12.0 } }

POST /api/http/predict  {"features":[1.2,0.5,-0.8,2.0]}
HTTP 200
{ "code": 0, "data": { "modelCode": "risk-model-v1", "score": 0.874352, "level": "HIGH" } }
```

把 Python 服务停掉再调用，返回 503 而不是 500：

```json
POST /api/http/calculate
HTTP 503
{ "code": 503, "message": "Python 服务不可达（http://127.0.0.1:8000），请确认已启动: Connection refused: no further information" }
```

---

## 七、方式三：异步任务 + Python Worker

长耗时任务不要用同步 HTTP 硬等。正确做法是：**提交任务立即返回 taskId，后台 Worker 执行 Python，客户端轮询状态**。

### 7.1 状态机

```
PENDING ──► RUNNING ──► SUCCESS
                    ├──► FAILED
                    ├──► TIMEOUT
                    └──► CANCELLED
```

任务记录用不可变 record 表达，每次状态变更生成新实例，由仓储原子替换：

```java
public record TaskRecord(
        String taskId, String taskType, String businessKey, JsonNode payload,
        TaskStatus status, int attempts, int maxAttempts,
        Instant createdAt, Instant startedAt, Instant finishedAt,
        JsonNode result, String errorCode, String errorMessage) {

    public static TaskRecord pending(String taskId, String taskType, String businessKey,
                                     JsonNode payload, int maxAttempts, Instant createdAt) { ... }

    public TaskRecord withRunning(int attempt, Instant startedAt) { ... }
    public TaskRecord withSuccess(JsonNode result, Instant finishedAt) { ... }
    public TaskRecord withFailure(TaskStatus status, String errorCode, String errorMessage, Instant finishedAt) { ... }
    public TaskRecord withCancelled(Instant finishedAt) { ... }

    public boolean isTerminal() { return status.isTerminal(); }
}
```

### 7.2 任务处理器：一种类型一个实现

```java
public interface PythonTaskHandler {
    String taskType();
    void validate(JsonNode payload);   // 提交时同步校验，失败直接 400
    JsonNode execute(JsonNode payload); // Worker 中执行
}
```

本项目有两个实现：

- `AnalyzeTaskHandler`（ANALYZE）：通过 ProcessBuilder 调 `analyze.py` 做统计分析
- `PredictTaskHandler`（PREDICT）：通过 HTTP 调 FastAPI 做模型预测

**参数校验放在提交时同步做**，避免把明显错误的请求丢进队列才发现。

### 7.3 提交：幂等 + 队列保护

```java
public TaskSubmitResponse submit(TaskSubmitRequest request) {
    String taskType = request.taskType().trim().toUpperCase(Locale.ROOT);
    PythonTaskHandler handler = handlers.get(taskType);
    if (handler == null) {
        throw new BusinessException(HttpStatus.BAD_REQUEST,
                "不支持的任务类型: " + taskType + "，可选类型: " + String.join(", ", supportedTaskTypes()));
    }

    handler.validate(request.payload());   // 同步校验

    String businessKey = normalizeBusinessKey(request.businessKey());
    if (businessKey != null) {
        Optional<TaskRecord> existing = repository.findByBusinessKey(businessKey);
        if (existing.isPresent()) {
            return toSubmitResponse(existing.get(), true);   // 命中幂等键
        }
    }

    TaskRecord candidate = TaskRecord.pending(UUID.randomUUID().toString(), taskType,
            businessKey, request.payload(), properties.getTask().getMaxAttempts(), Instant.now());
    TaskRecord stored = repository.saveIfAbsent(candidate);
    if (!stored.taskId().equals(candidate.taskId())) {
        return toSubmitResponse(stored, true);   // 并发提交命中幂等键
    }

    // 先登记 Future 再提交，避免任务极快完成时残留已结束的 Future
    FutureTask<Void> task = new FutureTask<>(() -> {
        runTask(stored.taskId());
        return null;
    });
    runningFutures.put(stored.taskId(), task);
    try {
        executor.execute(task);
    } catch (RejectedExecutionException ex) {
        runningFutures.remove(stored.taskId());
        repository.update(stored.taskId(), current -> current.withFailure(
                TaskStatus.FAILED, "QUEUE_FULL", "任务队列已满，请稍后重试", Instant.now()));
        throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "任务队列已满，请稍后重试");
    }
    return toSubmitResponse(stored, false);
}
```

线程池用 `AbortPolicy` 拒绝策略，队列满时直接返回 429，**而不是让 HTTP 请求线程去执行任务**（CallerRunsPolicy 会把请求线程拖住）。

这里有个容易忽略的顺序问题：如果先 `executor.submit()` 再把 `Future` 放进 `runningFutures`，任务极快完成时，`runTask` 末尾的 `remove` 会先于 `put` 执行，map 里就残留一个已结束的 `Future`。所以用 `FutureTask` **先登记、后提交**。

### 7.4 执行：重试与取消

```java
for (int attempt = 1; attempt <= maxAttempts; attempt++) {
    final int currentAttempt = attempt;
    if (isCancelled(taskId)) { return; }
    repository.update(taskId, current -> current.isTerminal()
            ? current : current.withRunning(currentAttempt, Instant.now()));
    if (isCancelled(taskId)) { return; }

    try {
        JsonNode executionResult = handler.execute(record.payload());
        repository.update(taskId, current -> current.isTerminal()
                ? current : current.withSuccess(executionResult, Instant.now()));
        return;
    } catch (PythonCallException ex) {
        boolean retry = ex.isRetryable() && attempt < maxAttempts;
        if (!retry) {
            TaskStatus status = ex.getErrorCode() == PythonErrorCode.TIMEOUT
                    ? TaskStatus.TIMEOUT : TaskStatus.FAILED;
            markFailure(taskId, status, ex.getErrorCode().name(), ex.getMessage());
            return;
        }
        if (!backoff(attempt)) {   // 指数退避，被中断则放弃
            markFailure(taskId, TaskStatus.FAILED, PythonErrorCode.INTERRUPTED.name(), "任务被中断");
            return;
        }
    }
}
```

两个细节值得注意：

- 每次状态更新前都检查 `isTerminal()`，**已取消的任务不会被后续结果覆盖**
- 重试只针对「可重试」错误（服务不可达、Python 5xx），业务错误和超时不重试

取消任务的实现：先在仓储里标记 CANCELLED，再 `future.cancel(true)` 中断 Worker 线程；如果任务正在跑 Python 进程，进程服务会捕获中断并 `destroyForcibly()` 杀掉子进程。

### 7.5 实测结果

提交任务立即返回 PENDING：

```json
POST /api/tasks
{"taskType":"ANALYZE","payload":{"values":[10,20,30,40,50]},"businessKey":"doc-demo-1719243803"}

HTTP 200
{ "code": 0, "data": {
    "taskId": "935d2f08-3319-44b1-a2e0-45dc6005c271",
    "taskType": "ANALYZE", "status": "PENDING", "duplicated": false
} }
```

轮询到结果（注意 `durationMs` 只有 54 毫秒，Python 进程启动 + 执行全流程）：

```json
GET /api/tasks/935d2f08-3319-44b1-a2e0-45dc6005c271
HTTP 200
{ "code": 0, "data": {
    "status": "SUCCESS", "attempts": 1, "maxAttempts": 3, "durationMs": 54,
    "result": { "count": 5, "sum": 150.0, "mean": 30.0, "min": 10.0, "max": 50.0,
                "stdDev": 14.142135623730951 }
} }
```

相同 `businessKey` 重复提交，命中幂等：

```json
{ "data": { "taskId": "935d2f08-3319-44b1-a2e0-45dc6005c271", "status": "SUCCESS", "duplicated": true } }
```

取消运行中的任务：

```json
POST /api/tasks/e0e1dbe5-.../cancel
HTTP 200
{ "data": { "status": "CANCELLED", "errorCode": "CANCELLED", "errorMessage": "任务已被取消" } }
```

进程超时（脚本睡 40 秒，配置超时 30 秒）：

```
最终状态: TIMEOUT | errorCode=TIMEOUT | attempts=1 | durationMs=30042
错误信息: Python 脚本执行超时（超过 30 秒）: analyze.py
```

Python 服务不可用时，异步任务重试 3 次后失败：

```
最终状态: FAILED | errorCode=SERVICE_UNAVAILABLE | attempts=3
```

---

## 八、工程化加分项

这几点不写也能跑，但生产项目里几乎是必需的。

**1. 统一响应结构**，并带上 `requestId`：

```java
public record ApiResponse<T>(int code, String message, T data, String requestId, Instant timestamp) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(0, "success", data, MDC.get("requestId"), Instant.now());
    }

    public static <T> ApiResponse<T> fail(int code, String message) {
        return new ApiResponse<>(code, message, null, MDC.get("requestId"), Instant.now());
    }
}
```

**2. requestId 过滤器**：透传或生成 `X-Request-Id`，写入 MDC 和响应头，日志格式里带上 `[req=%X{requestId}]`，Java 与 Python 两侧日志就能串起来。

**3. 全局异常处理**：对外只返回可读摘要，不暴露 Python Traceback、服务器绝对路径、环境变量。

```java
private static HttpStatus resolveStatus(PythonCallException ex) {
    return switch (ex.getErrorCode()) {
        case TIMEOUT -> HttpStatus.GATEWAY_TIMEOUT;                  // 504
        case SERVICE_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;   // 503
        case BUSINESS_ERROR -> HttpStatus.BAD_REQUEST;                // 400
        case REMOTE_ERROR -> resolveRemoteStatus(ex.getRemoteStatus());
        case SCRIPT_ERROR, INVALID_OUTPUT, INTERRUPTED -> HttpStatus.BAD_GATEWAY;  // 502
    };
}

// Python 侧 4xx 属于调用方参数问题，透传状态码；
// 5xx 统一映射为 502，避免把 Python 的 500 当成本服务的 500
private static HttpStatus resolveRemoteStatus(Integer remoteStatus) {
    if (remoteStatus != null && remoteStatus >= 400 && remoteStatus < 500) {
        HttpStatus resolved = HttpStatus.resolve(remoteStatus);
        return resolved != null ? resolved : HttpStatus.BAD_REQUEST;
    }
    return HttpStatus.BAD_GATEWAY;
}
```

**4. 环境自检接口** `GET /api/python/health`：一次性返回解释器是否存在、脚本目录是否可用、Python 服务是否连通，排查环境问题非常省事。

---

## 九、测试：27 个用例覆盖什么

```
[INFO] Tests run: 9  -- ApiIntegrationTest（真实启动 Spring 上下文 + Python 进程）
[INFO] Tests run: 4  -- PythonHttpServiceTest（MockRestServiceServer 模拟 Python 服务）
[INFO] Tests run: 6  -- PythonProcessServiceTest（真实启动 Python 进程）
[INFO] Tests run: 8  -- TaskServiceTest（状态机、重试、幂等、取消、队列拒绝）
[INFO] Tests run: 27, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

几个测试设计上的取舍：

- 进程调用测试**真的启动 Python**，并用 `Assumptions.assumeTrue` 判断解释器是否存在，没有 Python 的机器上会自动跳过而不是失败
- HTTP 测试用 `MockRestServiceServer.bindTo(RestClient.Builder)`，不依赖 Python 服务是否启动
- 任务测试注入假处理器 + 真实线程池，覆盖重试成功、不可重试失败、超时状态、幂等、取消运行中任务、队列满返回 429

另外提供了 `tools/smoke-test.ps1`，一条命令把全部接口和异常场景跑一遍。

---

## 十、我在搭建过程中踩到的 6 个真实问题

这部分是本文最有价值的地方，都是实际报错后定位出来的。

### 坑 1：以 jar 包方式运行时，启动直接失败

用 `mvn test` 和 `spring-boot:run` 都正常，但 `java -jar` 启动时报：

```
Caused by: java.nio.file.ProviderMismatchException
    at com.example.pyintegration.service.ScriptPathResolver.resolveScriptsDir(...)
```

原因：Spring Boot fat jar 里，`getProtectionDomain().getCodeSource().getLocation()` 返回的是 `jar:nested:/...jar/!BOOT-INF/classes/` 这类 URL，`Paths.get(uri)` 得到的是 ZipPath，再 `resolve()` 一个默认文件系统的相对路径就抛异常。

修复：**只接受 `file` 协议的代码位置**，其他协议直接返回 null；同时启动阶段只告警不失败，真正调用脚本时才报错。

```java
if (!"file".equalsIgnoreCase(location.getProtocol())) {
    // fat jar 运行时无法转换为文件路径
    return null;
}
```

### 坑 2：Jackson 链式调用把 payload 写成了数组

我原本写的是：

```java
JsonNode payload = objectMapper.createObjectNode()
        .putArray("values").add(1).add(2).add(3);
```

`putArray()` 返回的是 `ArrayNode`，继续 `.add()` 之后整个表达式变成了数组。Python 脚本正确地返回了「请求体必须是 JSON 对象」，Java 把它当成业务错误抛了出来。

教训：**构建 JSON 树时不要一路链式调用下去**，中间结果要显式接住：

```java
ObjectNode payload = objectMapper.createObjectNode();
payload.putArray("values").add(1).add(2).add(3);
```

### 坑 3：lambda 里引用 for 循环变量编译失败

```
[ERROR] TaskService.java:[174,47] lambda 表达式引用的本地变量必须是最终变量或实际上的最终变量
```

增强 for 循环的变量每轮都是新的，可以直接在 lambda 里用；但普通 `for (int attempt = 1; ...; attempt++)` 的计数器不是「实际上的最终变量」。加一个 `final int currentAttempt = attempt;` 即可。

### 坑 4：超时被当成可重试，一个任务跑了 90 秒

最初我把超时标记为 `retryable = true`。结果一个脚本睡 40 秒、配置超时 30 秒的任务，会重试 3 次，前后 90 秒才结束。

超时通常不是瞬时故障，而且长任务可能已经产生了部分副作用，重复执行的风险大于收益。**改成默认不重试**后，实测 30 秒准时结束并标记 TIMEOUT。

### 坑 5：Python 脚本收到 BOM 直接解析失败

用 PowerShell 管道测试脚本时，标准输入带上了 UTF-8 BOM，`json.loads` 报 `Unexpected UTF-8 BOM`。虽然 Java 侧写字节流不会带 BOM，但脚本作为通用工具应该更健壮，加了一行：

```python
raw = sys.stdin.read().lstrip("\ufeff")
```

### 坑 6：PowerShell 5.1 的两个编码问题

- `.ps1` 文件如果存成**无 BOM 的 UTF-8**，PowerShell 5.1 会按 ANSI 读取，脚本里的中文全部乱码。**脚本文件要存成带 BOM 的 UTF-8**。
- `Invoke-WebRequest` 遇到没有 charset 的 `application/json` 响应，会按 Latin-1 解码，中文变成乱码。冒烟脚本改用 `System.Net.Http.HttpClient` 后正常。

顺带一提，Spring Boot 3 返回 JSON 时不带 charset 是符合 RFC 8259 的（JSON 默认 UTF-8），问题在客户端解码而不在服务端。

---

## 十一、生产环境还要补什么

上生产前至少要补齐这些：

1. **超时**：进程、HTTP、任务分别设置，本项目已按通道配置
2. **重试**：只重试临时故障，指数退避 + 最大次数（本项目已实现）
3. **幂等**：唯一 taskId + 业务幂等键（本项目已实现）
4. **状态持久化**：示例用内存存储，重启会丢任务，生产要换数据库任务表
5. **鉴权与网络隔离**：Python 服务不应直接暴露公网；不要把用户输入拼成 shell 命令
6. **可观测性**：记录 requestId、taskId、排队时间、执行时间、成功率、错误码
7. **资源隔离**：Python 服务独立部署扩容，避免算法进程耗尽 Spring Boot 的 CPU 和内存
8. **部署**：Python 依赖用 `requirements.txt` 锁定版本 + 虚拟环境；FastAPI/Flask 不要用开发服务器上生产

## 十二、下一步：如何扩展

本项目的接口设计已经为替换实现留好了口子：

- **换成 Redis Streams / RabbitMQ**：`TaskService` 的 `runTask()` 逻辑不变，把「线程池执行」换成「Worker 消费队列消息」即可，状态机、幂等、重试、取消全部复用
- **换成数据库任务表**：实现 `TaskRepository` 接口（示例是 `InMemoryTaskRepository`），Spring 注入后其余代码零改动
- **加 gRPC**：需要高频、强类型契约时再引入，注意 proto 版本兼容与代码生成流程
- **嵌入 JVM（GraalPy / JEP）**：只有必须在 Java 进程内执行 Python 时才评估，上线前务必验证目标 Python 包的原生扩展兼容性

## 十三、总结

回到最初的问题：Spring Boot 调 Python 该怎么选？

- **少量、低频、耗时可控的脚本** → ProcessBuilder，注意超时、流消费和进程回收
- **需要 Python 生态（pandas / 模型 / 图像）的常规业务** → HTTP/REST，独立部署、隔离清晰
- **几十秒到几小时的长任务** → 队列 + Worker，提交即返回 taskId，状态可查可取消

三种方式没有优劣之分，只有是否匹配场景。真正决定项目质量的，是那些容易被跳过的工程细节：超时、重试、幂等、错误分类、日志追踪。
