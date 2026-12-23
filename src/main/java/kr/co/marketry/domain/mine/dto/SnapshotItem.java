package kr.co.marketry.domain.mine.dto;

import java.time.LocalDateTime;

public record SnapshotItem(Long id, String label, LocalDateTime createdAt, LocalDateTime updatedAt) {}
