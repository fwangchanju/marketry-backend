package kr.co.marketry.domain.setting.dto;

import java.math.BigDecimal;
import kr.co.marketry.domain.setting.enums.ColorLabel;

public record ScaleThresholdItem(Long id, BigDecimal thresholdPercent, String color, ColorLabel colorLabel) {}
