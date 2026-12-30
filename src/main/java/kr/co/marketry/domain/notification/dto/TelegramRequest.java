package kr.co.marketry.domain.notification.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 서식 없는 글자 메시지. HTML로 보내면 오류 원문에 섞인 꺾쇠 때문에 텔레그램이 메시지를 거절한다. */
public record TelegramRequest(
        @JsonProperty("chat_id") String chatId,
        @JsonProperty("text") String text) {

    /** 텔레그램이 한 메시지에 받는 최대 글자 수. 넘으면 메시지 전체가 거절된다. */
    private static final int TEXT_LIMIT = 4096;

    private static final String OMITTED = "\n…(이하 생략)";

    public static TelegramRequest of(String chatId, String text) {
        return new TelegramRequest(chatId, truncate(text));
    }

    private static String truncate(String text) {
        if (text.length() <= TEXT_LIMIT) {
            return text;
        }
        int end = TEXT_LIMIT - OMITTED.length();
        // 이모지처럼 두 칸을 쓰는 글자를 반으로 자르지 않는다.
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + OMITTED;
    }
}
