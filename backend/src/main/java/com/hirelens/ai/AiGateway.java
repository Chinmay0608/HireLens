package com.hirelens.ai;

public interface AiGateway {

    <T> AiResponse<T> executeStructured(AiRequest request, Class<T> responseType);
}
