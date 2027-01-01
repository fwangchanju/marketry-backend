package kr.co.marketry.domain.setting.controller;

import kr.co.marketry.domain.auth.service.CurrentUser;
import kr.co.marketry.domain.setting.service.ColorScaleService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RequestMapping("/api/settings/scale")
@RestController
@RequiredArgsConstructor
public class ColorScaleController {

    private final ColorScaleService colorScaleService;

    @GetMapping
    public kr.co.marketry.domain.setting.dto.ColorScaleResponse getScale() {
        return colorScaleService.getUserScale(CurrentUser.requireId());
    }
}
