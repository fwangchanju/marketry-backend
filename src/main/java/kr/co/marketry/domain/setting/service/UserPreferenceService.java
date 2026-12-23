package kr.co.marketry.domain.setting.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import kr.co.marketry.common.exception.BadRequestException;
import kr.co.marketry.common.exception.ErrorCode;
import kr.co.marketry.domain.auth.service.CurrentUser;
import kr.co.marketry.domain.setting.dto.PreferenceChangeRequest;
import kr.co.marketry.domain.setting.entity.UserPreference;
import kr.co.marketry.domain.setting.repository.UserPreferenceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UserPreferenceService {

    private static final int MAX_PAYLOAD_LENGTH = 100_000;

    private final UserPreferenceRepository userPreferenceRepository;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public Map<String, Object> getPreferences() {
        Long userId = CurrentUser.requireId();
        return userPreferenceRepository
                .findById(userId)
                .map(preference -> parsePayload(preference.getPayload()))
                .orElseGet(Map::of);
    }

    @Transactional
    public void replacePreferences(Map<String, Object> payload) {
        Long userId = CurrentUser.requireId();
        String json = toJson(payload == null ? Map.of() : payload);
        UserPreference preference =
                userPreferenceRepository.findById(userId).orElseGet(() -> UserPreference.createEmpty(userId));
        preference.overwrite(json);
        userPreferenceRepository.save(preference);
    }

    /** 보낸 항목만 바꾸고 나머지 저장값은 그대로 둔다. */
    @Transactional
    public void changePreferences(PreferenceChangeRequest request) {
        Long userId = CurrentUser.requireId();
        UserPreference preference = userPreferenceRepository
                .findWithLockByUserId(userId)
                .orElseGet(() -> UserPreference.createEmpty(userId));
        Map<String, Object> payload = new LinkedHashMap<>(parsePayload(preference.getPayload()));
        request.removedKeys().forEach(payload::remove);
        payload.putAll(request.values());
        String json = toJson(payload);
        if (json.length() > MAX_PAYLOAD_LENGTH) {
            throw new BadRequestException(ErrorCode.INVALID_INPUT);
        }
        preference.overwrite(json);
        userPreferenceRepository.save(preference);
    }

    private Map<String, Object> parsePayload(String payload) {
        try {
            return objectMapper.readValue(payload, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            throw new BadRequestException(ErrorCode.INVALID_INPUT, e);
        }
    }

    private String toJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new BadRequestException(ErrorCode.INVALID_INPUT, e);
        }
    }
}
