package kr.co.marketry.domain.custom.dto;

import jakarta.validation.constraints.NotBlank;

public record CreateSectorRequest(
        @NotBlank(message = "그룹명을 입력해주세요.") String name, Long parentId) {}
