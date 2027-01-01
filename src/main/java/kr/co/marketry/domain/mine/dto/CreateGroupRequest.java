package kr.co.marketry.domain.mine.dto;

import jakarta.validation.constraints.NotBlank;

public record CreateGroupRequest(
        @NotBlank(message = "그룹명을 입력해주세요.") String name, Long parentId) {}
