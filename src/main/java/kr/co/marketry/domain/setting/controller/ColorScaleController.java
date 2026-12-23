package kr.co.marketry.domain.setting.controller;

import jakarta.validation.Valid;
import kr.co.marketry.domain.auth.service.CurrentUser;
import kr.co.marketry.domain.setting.dto.ScaleThresholdItem;
import kr.co.marketry.domain.setting.dto.ScaleThresholdRequest;
import kr.co.marketry.domain.setting.service.ColorScaleService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RequestMapping({"/api/settings/scale", "/api/custom/scale"})
@RestController
@RequiredArgsConstructor
public class ColorScaleController {

    private final ColorScaleService colorScaleService;

    @GetMapping
    public kr.co.marketry.domain.setting.dto.ColorScaleResponse getScale() {
        return colorScaleService.getUserScale(CurrentUser.requireId());
    }

    @PostMapping
    public ScaleThresholdItem create(@RequestBody @Valid ScaleThresholdRequest request) {
        return colorScaleService.createThreshold(request);
    }

    @PutMapping("/{id}")
    public ScaleThresholdItem update(@PathVariable Long id, @RequestBody @Valid ScaleThresholdRequest request) {
        return colorScaleService.updateThreshold(id, request);
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable Long id) {
        colorScaleService.deleteThreshold(id);
    }
}
