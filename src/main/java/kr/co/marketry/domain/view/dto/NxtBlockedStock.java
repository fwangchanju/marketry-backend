package kr.co.marketry.domain.view.dto;

/** NXT 단독 시간대 팝업에 쓰는 'NXT에서 거래되다가 투자 유의 지정으로 막힌 종목'. orderWarning은 키움 값 그대로다. */
public record NxtBlockedStock(String stockCode, String stockName, String orderWarning) {}
