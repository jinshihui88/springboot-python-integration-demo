# -*- coding: utf-8 -*-
"""Python 计算服务：供 Spring Boot 通过 HTTP/REST 调用。

启动方式（开发环境）：
    uvicorn app:app --host 127.0.0.1 --port 8000

生产环境请使用正式 ASGI 部署方式（多 worker + 反向代理），不要直接用开发模式。
"""

import math
import time
from typing import List

from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field

app = FastAPI(title="Python Calculation API", version="1.0.0")

SUPPORTED_OPERATIONS = ("add", "subtract", "multiply", "divide")
MODEL_CODE = "risk-model-v1"


class CalculateRequest(BaseModel):
    """四则运算请求。"""

    a: float
    b: float
    operation: str


class PredictRequest(BaseModel):
    """模型预测请求。"""

    features: List[float] = Field(..., min_length=1, max_length=100)
    delayMs: int = Field(0, ge=0, le=60000)


@app.get("/health")
def health() -> dict:
    """健康检查接口。"""
    return {"status": "UP", "service": "python-calculation-api", "modelCode": MODEL_CODE}


@app.post("/api/calculate")
def calculate(request: CalculateRequest) -> dict:
    """四则运算接口。"""
    operation = request.operation.lower()
    if operation not in SUPPORTED_OPERATIONS:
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


@app.post("/api/predict")
def predict(request: PredictRequest) -> dict:
    """模型预测接口。

    示例使用确定性的线性加权 + Sigmoid 代替真实模型，
    实际项目中替换为已加载的模型推理逻辑即可。
    """
    if request.delayMs:
        # 仅用于演示长耗时任务的状态流转
        time.sleep(request.delayMs / 1000)

    weighted_sum = sum((0.5 + 0.1 * index) * value for index, value in enumerate(request.features))
    score = 1.0 / (1.0 + math.exp(-weighted_sum))

    if score >= 0.8:
        level = "HIGH"
    elif score >= 0.5:
        level = "MEDIUM"
    else:
        level = "LOW"

    return {"modelCode": MODEL_CODE, "score": round(score, 6), "level": level}
