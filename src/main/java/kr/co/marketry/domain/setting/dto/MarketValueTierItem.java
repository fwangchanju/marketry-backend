package kr.co.marketry.domain.setting.dto;

public record MarketValueTierItem(Long id, String label, Long thresholdValue, boolean isExcludedByDefault) {}
