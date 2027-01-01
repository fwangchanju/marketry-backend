package kr.co.marketry.domain.mine.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotNull;

public record GroupIdRequest(
        @NotNull(message = "그룹을 선택해주세요.") @JsonAlias("sectorId")
        Long groupId) {}
