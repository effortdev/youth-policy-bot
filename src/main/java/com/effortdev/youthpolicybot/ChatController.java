package com.effortdev.youthpolicybot;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;
    private final RagService ragService;
    private final PolicyAnswerService policyAnswerService;

    @GetMapping("/api/chat")
    public String chat(@RequestParam String message) {
        return chatService.ask(message);
    }

    @GetMapping("/api/rag")
    public String rag(@RequestParam String message) {
        return ragService.ask(message);
    }

    @GetMapping("/api/search")
    public List<RagService.SearchResult> search(@RequestParam String message) {
        return ragService.search(message);
    }

    @GetMapping("/api/policy")
    public String policy(@RequestParam String message) {
        return policyAnswerService.ask(message).text();
    }

    /** 답변 + 단계별 시간·토큰 (실험 5) */
    @GetMapping("/api/policy/debug")
    public PolicyAnswerService.Answer policyDebug(@RequestParam String message) {
        return policyAnswerService.ask(message);
    }

    /** LLM 없이 이해한 조건과 정책 카드만 (Java가 판단한 안내 포함) */
    @GetMapping("/api/policy/cards")
    public PolicyAnswerService.CardsResponse policyCards(@RequestParam String message) {
        return policyAnswerService.cards(message);
    }

    @GetMapping("/api/policy/extract")
    public PolicyAnswerService.Extraction extract(@RequestParam String message) {
        return policyAnswerService.extract(message);
    }

    @GetMapping("/api/policy/search")
    public PolicyAnswerService.SearchResponse policySearch(@RequestParam String message) {
        return policyAnswerService.search(message);
    }
}
