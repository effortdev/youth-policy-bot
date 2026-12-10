package com.effortdev.youthpolicybot;

import java.util.List;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.reader.markdown.MarkdownDocumentReader;
import org.springframework.ai.reader.markdown.config.MarkdownDocumentReaderConfig;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;

@Slf4j
@Configuration
public class VectorStoreConfig {

    @Bean
    public VectorStore vectorStore(EmbeddingModel embeddingModel,
            @Value("classpath:docs/하늘시_청년지원사업_안내_가상.md") Resource doc) {
        List<Document> read = new MarkdownDocumentReader(doc, MarkdownDocumentReaderConfig.defaultConfig()).get();

        // 제목 없는 청크(맨 위 인용문)는 제외하고, 제목을 본문 앞에 붙여 LLM과 임베딩 모두 섹션을 구분하게 한다
        List<Document> chunks = read.stream()
                .filter(d -> d.getMetadata().get("title") != null)
                .map(d -> new Document("## " + d.getMetadata().get("title") + "\n" + d.getText(), d.getMetadata()))
                .toList();

        log.info("MarkdownDocumentReader: {} -> 읽은 청크 {}개, 저장할 청크 {}개",
                doc.getFilename(), read.size(), chunks.size());
        chunks.forEach(d -> log.info("  청크: {} ({}자)", d.getMetadata().get("title"), d.getText().length()));

        SimpleVectorStore store = SimpleVectorStore.builder(embeddingModel).build();
        store.add(chunks);
        log.info("SimpleVectorStore 임베딩 완료: {}개", chunks.size());
        return store;
    }
}
