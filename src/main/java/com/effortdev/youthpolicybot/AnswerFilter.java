package com.effortdev.youthpolicybot;

import java.util.regex.Pattern;

/**
 * LLM 답변 후처리. 줄 앞의 "#"(제목 표시)과 URL을 지운다 (실험 7·8, 12/14).
 * 스트리밍 조각이 "www.ul" + "san.go.kr"처럼 나뉘어 와도 처리하도록 공백이 올 때까지 단어를 잡아 둔다.
 * 답변 하나에 하나씩 만들고, 끝나면 {@link #finish()}로 남은 단어를 내보낸다 (상태가 있다).
 */
class AnswerFilter {

    private static final Pattern URL = Pattern.compile(
            "(?i)(?:https?://|www\\.)[^\\s)\\]>\"']*"
                    + "|[a-z0-9.-]+\\.(?:go|or|co|ac|re|ne)\\.kr[^\\s)\\]>\"']*"
                    + "|[a-z0-9.-]+\\.(?:com|net|org)\\b[^\\s)\\]>\"']*");
    private static final Pattern EMPTY_BRACKETS = Pattern.compile("\\(\\s*\\)|\\[\\s*]");

    private final StringBuilder word = new StringBuilder();
    private boolean lineStart = true;
    /** 방금 단어를 통째로 지웠으면 뒤따르는 공백 하나도 지운다 ("주소 www.x.kr 에서" → "주소 에서") */
    private boolean dropped;

    /** 전체 텍스트를 한 번에 처리 */
    static String clean(String text) {
        AnswerFilter f = new AnswerFilter();
        return f.apply(text) + f.finish();
    }

    String apply(String chunk) {
        StringBuilder out = new StringBuilder();
        for (char ch : chunk.toCharArray()) {
            if (lineStart && (ch == '#' || ch == ' ' || ch == '\t')) {
                continue;
            }
            lineStart = false;
            if (!Character.isWhitespace(ch)) {
                word.append(ch);
                continue;
            }
            out.append(flushWord());
            if (!(dropped && ch == ' ')) {
                out.append(ch);
            }
            dropped = false;
            lineStart = ch == '\n';
        }
        return out.toString();
    }

    String finish() {
        return flushWord();
    }

    private String flushWord() {
        if (word.isEmpty()) {
            return "";
        }
        String w = word.toString();
        word.setLength(0);
        String cleaned = EMPTY_BRACKETS.matcher(URL.matcher(w).replaceAll("")).replaceAll("");
        dropped = cleaned.isEmpty();
        return cleaned;
    }
}
