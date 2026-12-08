#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""批量统计分析脚本：供 Spring Boot 通过 ProcessBuilder 调用（可用于异步任务）。

输入示例：
    {"values": [1.0, 2.0, 3.0], "delayMs": 0}

输出示例：
    {"status": "success", "data": {"count": 3, "sum": 6.0, "mean": 2.0, ...}}

退出码：0 成功，2 业务错误，其他为未预期异常。
"""

import json
import statistics
import sys
import time

MAX_VALUES = 100_000
MAX_DELAY_MS = 60_000


def log(message: str) -> None:
    print(f"[analyze] {message}", file=sys.stderr, flush=True)


def analyze(data: dict) -> dict:
    """计算基础统计指标。"""
    if "values" not in data:
        raise ValueError("缺少字段: values")

    raw_values = data["values"]
    if not isinstance(raw_values, list) or not raw_values:
        raise ValueError("values 必须是非空数组")
    if len(raw_values) > MAX_VALUES:
        raise ValueError(f"values 最多 {MAX_VALUES} 个元素")

    values = [float(value) for value in raw_values]

    delay_ms = data.get("delayMs") or 0
    if not isinstance(delay_ms, (int, float)) or delay_ms < 0 or delay_ms > MAX_DELAY_MS:
        raise ValueError(f"delayMs 必须是 0 到 {MAX_DELAY_MS} 之间的数值")
    if delay_ms:
        # 仅用于演示长耗时任务的状态流转
        log(f"模拟耗时 {int(delay_ms)} 毫秒")
        time.sleep(delay_ms / 1000)

    return {
        "count": len(values),
        "sum": sum(values),
        "mean": statistics.fmean(values),
        "min": min(values),
        "max": max(values),
        "stdDev": statistics.pstdev(values) if len(values) > 1 else 0.0,
    }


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

    log(f"收到 {len(data.get('values') or [])} 个数值")

    try:
        result = analyze(data)
    except (TypeError, ValueError) as exc:
        log(f"业务错误: {exc}")
        print(json.dumps({"status": "error", "message": str(exc)}, ensure_ascii=False))
        return 2

    print(json.dumps({"status": "success", "data": result}, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
