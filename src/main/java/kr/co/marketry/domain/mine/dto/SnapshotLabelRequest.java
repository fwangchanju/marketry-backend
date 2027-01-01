package kr.co.marketry.domain.mine.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SnapshotLabelRequest(
        @NotBlank(message = "버전명을 입력해주세요.") @Size(max = 50, message = "버전명은 50자까지 입력할 수 있습니다.")
        String label) {}
