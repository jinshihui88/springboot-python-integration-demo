# Spring Boot 调用 Python 程序：三种方式实战示例

本项目演示 Spring Boot 调用 Python 的三种落地方式，并配套完整的单元测试与端到端冒烟脚本。

| 方式 | 接口 | 说明 |
| --- | --- | --- |
| 方式一：ProcessBuilder | `POST /api/process/calculate` | 启动本地 Python 进程执行脚本 |
| 方式二：HTTP / REST | `POST /api/http/calculate`、`POST /api/http/predict` | 调用独立的 Python FastAPI 服务 |
| 方式三：异步任务 | `POST /api/tasks`、`GET /api/tasks/{taskId}` | 内置线程池队列 + Python Worker，支持状态查询、幂等、重试、取消 |

完整教程见 [docs/SpringBoot调用Python程序实战教程.md](docs/SpringBoot调用Python程序实战教程.md)。

## 环境要求

- JDK 17+
- Maven 3.8+
- Python 3.10+（示例环境为 Python 3.15.1）

## 目录结构

```
springboot-python-integration-demo
├── backend/                     Spring Boot 工程（Java 17 + Spring Boot 3.5.16）
│   └── src/main/java/com/example/pyintegration
│       ├── common/              统一响应、requestId 过滤器
│       ├── config/              Python 配置、RestClient、任务线程池
│       ├── controller/          三种方式的 REST 接口
│       ├── dto/                 请求与响应对象
│       ├── exception/           异常与全局异常处理
│       ├── model/               任务状态与任务记录
│       ├── repository/          任务存储（内存实现，可替换为数据库）
│       └── service/             进程调用、HTTP 调用、任务调度
├── python/
│   ├── scripts/                 方式一脚本：calculate.py、analyze.py
│   ├── api/app.py               方式二服务：FastAPI
│   └── requirements.txt         锁定的 Python 依赖版本
├── tools/                       启动与冒烟测试脚本
└── docs/                        教程文档
```

## 快速开始

1. 修改 Python 解释器路径（按本机实际路径）：

   `backend/src/main/resources/application.yml` 中的 `python.executable`，或通过环境变量 `PYTHON_EXECUTABLE` 指定。

2. 启动 Python 服务（会自动创建虚拟环境并安装依赖）：

   ```powershell
   powershell -ExecutionPolicy Bypass -File tools/start-python.ps1
   ```

3. 启动 Spring Boot 后端：

   ```powershell
   powershell -ExecutionPolicy Bypass -File tools/start-backend.ps1
   ```

4. 运行端到端冒烟测试：

   ```powershell
   powershell -ExecutionPolicy Bypass -File tools/smoke-test.ps1
   ```

也可以直接打包运行：

```powershell
cd backend
mvn clean package
java -jar target/springboot-python-integration-1.0.0.jar
```

## 接口一览

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/python/health` | Python 环境自检：解释器、脚本目录、Python 服务连通性 |
| POST | `/api/process/calculate` | 方式一：进程调用四则运算 |
| POST | `/api/http/calculate` | 方式二：HTTP 调用四则运算 |
| POST | `/api/http/predict` | 方式二：HTTP 调用模型预测 |
| POST | `/api/tasks` | 方式三：提交异步任务（ANALYZE / PREDICT） |
| GET | `/api/tasks/{taskId}` | 方式三：查询任务详情 |
| GET | `/api/tasks?limit=20` | 方式三：查询最近任务 |
| POST | `/api/tasks/{taskId}/cancel` | 方式三：取消任务 |
| GET | `/api/tasks/types` | 方式三：支持的任务类型 |

## 测试

```powershell
cd backend
mvn test
```

共 27 个用例，覆盖进程调用（含超时、业务错误、脚本名校验）、HTTP 调用（成功、4xx、5xx）、任务状态机（成功、重试、失败、超时、幂等、取消、队列拒绝）以及接口集成测试。

## 说明

- 异步任务示例使用内存队列与内存任务表，生产环境请替换为 Redis Streams / RabbitMQ 与数据库任务表，接口保持不变。
- Python 服务示例中的「模型」为确定性计算，仅用于演示调用链路。
