package kr.co.marketry.domain.mine.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateGroupRequest(
        @NotBlank(message = "그룹명을 입력해주세요.") @Size(max = 12, message = "그룹명은 12자까지 입력할 수 있습니다.")
        String name,

        Long parentId) {}
