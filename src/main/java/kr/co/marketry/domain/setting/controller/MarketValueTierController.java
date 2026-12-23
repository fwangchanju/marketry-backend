package kr.co.marketry.domain.setting.controller;

import java.util.List;
import kr.co.marketry.domain.auth.service.CurrentUser;
import kr.co.marketry.domain.setting.dto.MarketValueTierItem;
import kr.co.marketry.domain.setting.service.MarketValueTierThresholdService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping({"/api/settings/value-tiers", "/api/custom/value-tiers"})
@RequiredArgsConstructor
public class MarketValueTierController {

    private final MarketValueTierThresholdService marketValueTierThresholdService;

    @GetMapping
    public List<MarketValueTierItem> getValueTiers() {
        return marketValueTierThresholdService.getValueTiers(CurrentUser.requireId());
    }
}
