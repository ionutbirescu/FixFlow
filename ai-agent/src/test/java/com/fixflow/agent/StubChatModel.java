package com.fixflow.agent;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.List;
import java.util.function.Function;

class StubChatModel implements ChatModel {

    private final Function<Prompt, String> responder;

    StubChatModel(String fixedResponse) {
        this(prompt -> fixedResponse);
    }

    StubChatModel(Function<Prompt, String> responder) {
        this.responder = responder;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        AssistantMessage assistantMessage = new AssistantMessage(responder.apply(prompt));
        Generation generation = new Generation(assistantMessage);
        return new ChatResponse(List.of(generation), ChatResponseMetadata.builder().build());
    }
}
