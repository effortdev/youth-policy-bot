package com.effortdev.youthpolicybot;

/**
 * 스트리밍 답변에서 줄 앞의 "#"(제목 표시)을 지운다. "##"와 " 제목"처럼 조각이 나뉘어 와도 처리하도록
 * 지금 줄 앞에 있는지를 기억한다. 답변 하나에 하나씩 만든다 (상태가 있다).
 */
class HeadingFilter {

    private boolean lineStart = true;

    String apply(String chunk) {
        StringBuilder out = new StringBuilder();
        for (char ch : chunk.toCharArray()) {
            if (lineStart && (ch == '#' || ch == ' ' || ch == '\t')) {
                continue;
            }
            out.append(ch);
            lineStart = ch == '\n';
        }
        return out.toString();
    }
}
