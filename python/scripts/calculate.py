#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""四则运算脚本：供 Spring Boot 通过 ProcessBuilder 调用。

调用约定：
1. 请求 JSON 从标准输入读取（不使用命令行参数，避免长度限制与参数注入）；
2. 标准输出只写结构化 JSON，调试日志一律写标准错误；
3. 退出码：0 成功，2 业务错误（例如除数为 0），其他为未预期异常。
"""

import json
import sys

SUPPORTED_OPERATIONS = ("add", "subtract", "multiply", "divide")


def log(message: str) -> None:
    """日志写标准错误，避免污染标准输出中的 JSON。"""
    print(f"[calculate] {message}", file=sys.stderr, flush=True)


def calculate(data: dict) -> dict:
    """执行四则运算，返回结果字典。"""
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
