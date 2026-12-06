package kr.co.marketry.domain.custom.dto;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;

public record BulkUnassignRequest(
        @NotEmpty(message = "종목을 하나 이상 선택해주세요.") List<String> stockCodes) {}
