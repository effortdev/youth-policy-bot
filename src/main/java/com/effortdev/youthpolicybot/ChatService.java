package com.effortdev.youthpolicybot;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

@Service
public class ChatService {

    private final ChatClient chatClient;

    public ChatService(ChatClient.Builder builder) {
        this.chatClient = builder
                .defaultSystem("너는 한국 청년정책 안내 상담원이야. 한국어로 짧고 명확하게 답해. "
                        + "3문장 이내로 핵심만 답해. 표나 제목은 쓰지 마.")
                .build();
    }

    public String ask(String message) {
        return chatClient.prompt().user(message).call().content();
    }
}
