package com.hirelens.ai;

public record AiResponse<T>(
        T data,
        AiExecutionMetadata metadata) {
}
