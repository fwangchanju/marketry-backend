package kr.co.marketry.domain.setting.service;

import java.util.Comparator;
import java.util.List;
import kr.co.marketry.common.exception.ConflictException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.common.exception.NotFoundException;
import kr.co.marketry.domain.auth.service.CurrentUser;
import kr.co.marketry.domain.setting.dto.ColorScaleResponse;
import kr.co.marketry.domain.setting.dto.ScaleThresholdItem;
import kr.co.marketry.domain.setting.dto.ScaleThresholdRequest;
import kr.co.marketry.domain.setting.entity.ColorScaleThreshold;
import kr.co.marketry.domain.setting.repository.ColorScaleThresholdRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 히트맵 색상 스케일(사용자 설정 색상 구간) 조회/개별 CRUD. KOSPI/KOSDAQ 구분 없이 앱 전체에 단 하나의 설정만 존재한다. */
@Service
@Transactional
@RequiredArgsConstructor
public class ColorScaleService {

    private final ColorScaleThresholdRepository colorScaleThresholdRepository;

    @Transactional(readOnly = true)
    public ColorScaleResponse getScale() {
        Long userId = CurrentUser.currentId();
        if (userId == null) {
            return getDefaultScale();
        }
        return getUserScale(userId);
    }

    /** 색상 스케일 기본값은 백엔드가 들고 있지 않다 — 프론트가 내장 프리셋으로 폴백한다(heatmapColorScale.ts).
     * 비로그인과 가입 직후 사용자(가입할 때 색상 구간을 복제하지 않는다)가 같은 기본 색을 쓰도록 빈 목록만 내려준다. */
    @Transactional(readOnly = true)
    public ColorScaleResponse getDefaultScale() {
        return new ColorScaleResponse(List.of());
    }

    @Transactional(readOnly = true)
    public ColorScaleResponse getUserScale(Long userId) {
        List<ScaleThresholdItem> thresholds = colorScaleThresholdRepository.findAllByUserId(userId).stream()
                .sorted(Comparator.comparing(ColorScaleThreshold::getThresholdPercent))
                .map(this::toItem)
                .toList();
        return new ColorScaleResponse(thresholds);
    }

    public ScaleThresholdItem createThreshold(ScaleThresholdRequest request) {
        Long userId = CurrentUser.requireId();
        if (colorScaleThresholdRepository.existsByUserIdAndThresholdPercent(userId, request.thresholdPercent())) {
            throw new ConflictException(ErrorCode.SCALE_THRESHOLD_DUPLICATE, request.thresholdPercent());
        }
        var entity =
                ColorScaleThreshold.create(userId, request.thresholdPercent(), request.color(), request.colorLabel());
        return toItem(colorScaleThresholdRepository.save(entity));
    }

    public ScaleThresholdItem updateThreshold(Long id, ScaleThresholdRequest request) {
        Long userId = CurrentUser.requireId();
        var entity = colorScaleThresholdRepository
                .findByIdAndUserId(id, userId)
                .orElseThrow(() -> new NotFoundException(ErrorCode.SCALE_THRESHOLD_NOT_FOUND, id));
        if (colorScaleThresholdRepository.existsByUserIdAndThresholdPercentAndIdNot(
                userId, request.thresholdPercent(), id)) {
            throw new ConflictException(ErrorCode.SCALE_THRESHOLD_DUPLICATE, request.thresholdPercent());
        }
        entity.update(request.thresholdPercent(), request.color(), request.colorLabel());
        return toItem(entity);
    }

    public void deleteThreshold(Long id) {
        Long userId = CurrentUser.requireId();
        if (colorScaleThresholdRepository.findByIdAndUserId(id, userId).isEmpty()) {
            throw new NotFoundException(ErrorCode.SCALE_THRESHOLD_NOT_FOUND, id);
        }
        colorScaleThresholdRepository.deleteByIdAndUserId(id, userId);
    }

    private ScaleThresholdItem toItem(ColorScaleThreshold entity) {
        return new ScaleThresholdItem(
                entity.getId(), entity.getThresholdPercent(), entity.getColor(), entity.getColorLabel());
    }
}
