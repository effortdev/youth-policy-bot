package com.effortdev.youthpolicybot;

import java.util.List;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;

@Service
public class RagService {

    private static final int TOP_K = 3;

    private final ChatClient chatClient;
    private final VectorStore vectorStore;

    public RagService(ChatClient.Builder builder, SimpleVectorStore vectorStore) {
        this.vectorStore = vectorStore;
        this.chatClient = builder
                .defaultSystem("너는 한국 청년정책 안내 상담원이야. "
                        + "주어진 문서 내용만 근거로 답해. 문서에 없으면 '해당 정보를 찾을 수 없습니다'라고 답해. "
                        + "3문장 이내로 핵심만 답해. 표나 제목은 쓰지 마.")
                .defaultAdvisors(QuestionAnswerAdvisor.builder(vectorStore)
                        .searchRequest(SearchRequest.builder().topK(TOP_K).build())
                        .build())
                .build();
    }

    public String ask(String message) {
        return chatClient.prompt().user(message).call().content();
    }

    public List<SearchResult> search(String message) {
        return vectorStore.similaritySearch(SearchRequest.builder().query(message).topK(TOP_K).build())
                .stream()
                .map(d -> new SearchResult((String) d.getMetadata().get("title"), d.getScore(), d.getText()))
                .toList();
    }

    public record SearchResult(String title, Double score, String text) {
    }
}
