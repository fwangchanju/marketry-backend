package kr.co.marketry.domain.setting.dto;

import java.util.List;
import java.util.Map;

/** 바꾼 설정만 담는다. values는 새 값(null도 값이다), removedKeys는 지워서 기본값으로 되돌릴 이름이다. */
public record PreferenceChangeRequest(Map<String, Object> values, List<String> removedKeys) {

    public PreferenceChangeRequest {
        if (values == null) {
            values = Map.of();
        }
        if (removedKeys == null) {
            removedKeys = List.of();
        }
    }
}
