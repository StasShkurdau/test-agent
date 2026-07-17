package model

/** Модель — это просто функция (история, инструменты) -> ответ. */
typealias Model = (messages: List<Message>, tools: List<Tool>) -> ModelResponse
