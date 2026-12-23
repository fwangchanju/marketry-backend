package kr.co.marketry.domain.setting.controller;

import java.util.Map;
import kr.co.marketry.domain.setting.dto.PreferenceChangeRequest;
import kr.co.marketry.domain.setting.service.UserPreferenceService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping({"/api/settings/preferences", "/api/custom/preferences"})
@RequiredArgsConstructor
public class UserPreferenceController {

    private final UserPreferenceService userPreferenceService;

    @GetMapping
    public Map<String, Object> getPreferences() {
        return userPreferenceService.getPreferences();
    }

    @PutMapping
    public void replacePreferences(@RequestBody Map<String, Object> payload) {
        userPreferenceService.replacePreferences(payload);
    }

    @PatchMapping
    public void changePreferences(@RequestBody PreferenceChangeRequest request) {
        userPreferenceService.changePreferences(request);
    }
}
