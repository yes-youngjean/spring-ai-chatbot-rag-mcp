package com.jscode.chat.service;

import org.jspecify.annotations.Nullable;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

@Service
public class ChatService {

    private final ChatClient chatClient;

    public ChatService(ChatClient.Builder chatClientBuilder, Advisor[] advisor) {
        this.chatClient = chatClientBuilder.defaultAdvisors(advisor).build();
    }


    public Flux<String> stream(Prompt prompt,
                               String conversationId) {
        return prepareRequest(prompt, conversationId)
                .stream()
                .content();
    }


    public @Nullable ChatResponse call(Prompt prompt,
                                       String conversationId) {
        return prepareRequest(prompt, conversationId)
                .call()
                .chatResponse();
    }


    private ChatClient.ChatClientRequestSpec prepareRequest(Prompt prompt,
                                                            String conversationId) {
        return chatClient
                .prompt(prompt)
                .advisors(advisorSpec -> advisorSpec.param(ChatMemory.CONVERSATION_ID, conversationId));
    }
}
