package kr.co.marketry.domain.banner.service;

import java.net.URI;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import kr.co.marketry.common.enums.Zone;
import kr.co.marketry.domain.banner.dto.ActiveBannerResponse;
import kr.co.marketry.domain.banner.dto.BannerCampaignResponse;
import kr.co.marketry.domain.banner.dto.BannerRotationSettingRequest;
import kr.co.marketry.domain.banner.dto.BannerRotationSettingResponse;
import kr.co.marketry.domain.banner.entity.BannerCampaign;
import kr.co.marketry.domain.banner.entity.BannerRotationSetting;
import kr.co.marketry.domain.banner.enums.BannerType;
import kr.co.marketry.domain.banner.repository.BannerCampaignRepository;
import kr.co.marketry.domain.banner.repository.BannerRotationSettingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class BannerCampaignService {

    private static final int MAX_TITLE_LENGTH = 100;
    private static final int MAX_NOTICE_LENGTH = 200;
    private static final int DEFAULT_ROTATION_INTERVAL_SECONDS = 10;

    private final BannerCampaignRepository repository;
    private final BannerRotationSettingRepository rotationSettingRepository;
    private final BannerImageProcessor imageProcessor;

    @Transactional(readOnly = true)
    public List<BannerCampaignResponse> list() {
        LocalDateTime now = now();
        return repository.findAllByOrderByStartsAtDesc().stream()
                .map(item -> toResponse(item, now))
                .toList();
    }

    @Transactional
    public BannerCampaignResponse create(
            String type,
            String title,
            String text,
            String linkUrl,
            String startsAt,
            String endsAt,
            int textScalePercent,
            boolean textBold,
            byte[] imageBytes) {
        DraftValues values =
                validate(type, title, text, linkUrl, startsAt, endsAt, textScalePercent, textBold, imageBytes, null);
        BannerCampaign campaign = BannerCampaign.draft(
                values.type(),
                values.title(),
                values.text(),
                values.textScalePercent(),
                values.textBold(),
                values.linkUrl(),
                values.image(),
                values.imageContentType(),
                values.startsAt(),
                values.endsAt());
        return toResponse(repository.save(campaign), now());
    }

    @Transactional
    public BannerCampaignResponse update(
            long id,
            String type,
            String title,
            String text,
            String linkUrl,
            String startsAt,
            String endsAt,
            int textScalePercent,
            boolean textBold,
            byte[] imageBytes) {
        BannerCampaign campaign = find(id);
        if (campaign.getApprovedAt() != null
                && campaign.getEndsAt() != null
                && !campaign.getEndsAt().isAfter(now())) {
            campaign.cancelApproval();
        }
        DraftValues values = validate(
                type, title, text, linkUrl, startsAt, endsAt, textScalePercent, textBold, imageBytes, campaign);
        campaign.update(
                values.type(),
                values.title(),
                values.text(),
                values.textScalePercent(),
                values.textBold(),
                values.linkUrl(),
                values.image(),
                values.imageContentType(),
                values.startsAt(),
                values.endsAt());
        return toResponse(repository.save(campaign), now());
    }

    @Transactional
    public BannerCampaignResponse approve(long id) {
        BannerCampaign campaign = find(id);
        if (campaign.getApprovedAt() != null) {
            return toResponse(campaign, now());
        }
        LocalDateTime now = now();
        if (campaign.getStartsAt() == null
                || (campaign.getEndsAt() != null && !campaign.getEndsAt().isAfter(campaign.getStartsAt()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "게시 시작·종료 시각을 확인해 주세요.");
        }
        if (campaign.getEndsAt() != null && !campaign.getEndsAt().isAfter(now)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "종료 시각이 이미 지났습니다. 종료 시각을 다시 정해 주세요.");
        }
        campaign.approve();
        return toResponse(repository.save(campaign), now);
    }

    @Transactional
    public BannerCampaignResponse cancelScheduled(long id) {
        BannerCampaign campaign = find(id);
        LocalDateTime now = now();
        if (campaign.getApprovedAt() == null
                || !campaign.getStartsAt().isAfter(now)
                || (campaign.getEndsAt() != null && !campaign.getEndsAt().isAfter(now))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "예약된 배너만 예약을 취소할 수 있습니다.");
        }
        campaign.cancelApproval();
        return toResponse(repository.save(campaign), now);
    }

    @Transactional
    public void deleteCampaign(long id) {
        BannerCampaign campaign = find(id);
        LocalDateTime now = now();
        boolean ended = campaign.getEndsAt() != null && !campaign.getEndsAt().isAfter(now);
        if (campaign.getApprovedAt() != null && ended == false) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "게시 중이거나 예약된 배너는 삭제할 수 없습니다.");
        }
        repository.delete(campaign);
    }

    @Transactional
    public BannerCampaignResponse endCampaign(long id) {
        BannerCampaign campaign = find(id);
        LocalDateTime now = now();
        if (campaign.getApprovedAt() == null
                || campaign.getStartsAt().isAfter(now)
                || (campaign.getEndsAt() != null && !campaign.getEndsAt().isAfter(now))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "게재 중인 배너만 종료할 수 있습니다.");
        }
        campaign.replaceEndAt(now);
        return toResponse(repository.save(campaign), now);
    }

    @Transactional(readOnly = true)
    public ActiveBannerResponse active() {
        LocalDateTime now = now();
        List<BannerCampaign> activeCampaigns = repository.findActive(now);
        int intervalSeconds = rotationIntervalSeconds();
        long nowMillis = toEpochMillis(now);
        LocalDateTime earliestEnd = activeCampaigns.stream()
                .map(BannerCampaign::getEndsAt)
                .filter(value -> value != null)
                .min(Comparator.naturalOrder())
                .orElse(null);
        LocalDateTime nextStart = repository
                .findFirstByApprovedAtIsNotNullAndStartsAtAfterOrderByStartsAtAsc(now)
                .map(BannerCampaign::getStartsAt)
                .orElse(null);
        LocalDateTime nextChange = earlier(earliestEnd, nextStart);

        BannerCampaign selected = null;
        LocalDateTime nextRefresh = nextChange;
        if (!activeCampaigns.isEmpty()) {
            selected = activeCampaigns.get(rotationIndex(nowMillis, intervalSeconds, activeCampaigns.size()));
        }
        if (activeCampaigns.size() > 1) {
            long intervalMillis = intervalSeconds * 1_000L;
            long nextBoundaryMillis = (Math.floorDiv(nowMillis, intervalMillis) + 1) * intervalMillis;
            nextRefresh = earlier(
                    LocalDateTime.ofInstant(Instant.ofEpochMilli(nextBoundaryMillis), Zone.KST.zoneId()), nextChange);
        }
        if (nextRefresh == null) {
            nextRefresh = now.plusSeconds(intervalSeconds);
        }
        return new ActiveBannerResponse(
                selected != null,
                selected == null ? null : selected.getId(),
                selected == null ? null : selected.getType(),
                selected == null ? null : selected.getTitle(),
                selected == null ? null : selected.getText(),
                selected == null ? null : selected.getLinkUrl(),
                selected == null ? null : publicImageUrl(selected),
                selected == null ? null : selected.getImageContentType(),
                nextRefresh,
                selected == null ? 100 : selected.getTextScalePercent(),
                selected != null && selected.isTextBold(),
                activeCampaigns.stream().map(this::toActiveItem).toList(),
                intervalSeconds,
                nowMillis,
                nextChange == null ? null : toEpochMillis(nextChange));
    }

    @Transactional(readOnly = true)
    public BannerRotationSettingResponse rotationSetting() {
        BannerRotationSetting setting = rotationSettingRepository
                .findById(BannerRotationSetting.SINGLETON_ID)
                .orElse(null);
        return new BannerRotationSettingResponse(
                setting == null ? DEFAULT_ROTATION_INTERVAL_SECONDS : setting.getIntervalSeconds(),
                setting != null,
                setting == null ? null : setting.getUpdatedAt());
    }

    @Transactional
    public BannerRotationSettingResponse updateRotationSetting(BannerRotationSettingRequest request) {
        int intervalSeconds = request.intervalSeconds();
        if (intervalSeconds < 5 || intervalSeconds > 60 || intervalSeconds % 5 != 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "배너 전환 간격을 다시 선택해 주세요.");
        }
        BannerRotationSetting setting = rotationSettingRepository
                .findById(BannerRotationSetting.SINGLETON_ID)
                .orElseGet(BannerRotationSetting::create);
        setting.update(intervalSeconds);
        return toRotationSettingResponse(rotationSettingRepository.save(setting));
    }

    @Transactional(readOnly = true)
    public ImagePayload adminImage(long id) {
        return image(find(id));
    }

    @Transactional(readOnly = true)
    public ImagePayload publicImage(long id) {
        BannerCampaign current = repository.findActive(now()).stream()
                .filter(campaign -> campaign.getId().equals(id))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return image(current);
    }

    private DraftValues validate(
            String rawType,
            String rawTitle,
            String rawText,
            String rawLinkUrl,
            String rawStartsAt,
            String rawEndsAt,
            int textScalePercent,
            boolean textBold,
            byte[] imageBytes,
            BannerCampaign existing) {
        BannerType type;
        try {
            type = BannerType.valueOf(rawType);
        } catch (RuntimeException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "배너 종류를 선택해 주세요.");
        }
        String title = rawTitle == null ? "" : rawTitle.strip();
        String text = rawText == null ? "" : rawText.strip();
        String linkUrl = rawLinkUrl == null ? "" : rawLinkUrl.strip();
        if (title.isEmpty() || title.length() > MAX_TITLE_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "제목은 1~100자로 입력해 주세요.");
        }
        if (type == BannerType.NOTICE && (text.isEmpty() || text.length() > MAX_NOTICE_LENGTH)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "공지 문구는 1~200자로 입력해 주세요.");
        }
        if (type == BannerType.AD && text.length() > MAX_NOTICE_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "배너 설명은 200자 이하로 입력해 주세요.");
        }
        if (textScalePercent != 80 && textScalePercent != 100 && textScalePercent != 120) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "글자 크기를 다시 선택해 주세요.");
        }
        validateLink(linkUrl);
        LocalDateTime startsAt = parseDate(rawStartsAt, "게시 시작 시각");
        LocalDateTime endsAt = rawEndsAt == null || rawEndsAt.isBlank() ? null : parseDate(rawEndsAt, "게시 종료 시각");
        if (endsAt != null && !endsAt.isAfter(startsAt)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "종료 시각은 시작 시각보다 뒤여야 합니다.");
        }
        byte[] image = null;
        String contentType = null;
        if (type == BannerType.AD) {
            if (imageBytes != null && imageBytes.length > 0) {
                BannerImageProcessor.ProcessedBannerImage processed = imageProcessor.validate(imageBytes);
                image = processed.bytes();
                contentType = processed.contentType();
            } else if (existing != null) {
                image = existing.getImage();
                contentType = existing.getImageContentType();
            }
            if (image == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "광고 이미지를 올려 주세요.");
            }
        }
        return new DraftValues(
                type,
                title,
                emptyToNull(text),
                textScalePercent,
                textBold,
                emptyToNull(linkUrl),
                startsAt,
                endsAt,
                image,
                contentType);
    }

    private void validateLink(String linkUrl) {
        if (linkUrl.isEmpty()) return;
        try {
            URI uri = URI.create(linkUrl);
            if (uri.isAbsolute()) {
                if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                        || uri.getHost() == null) {
                    throw new IllegalArgumentException();
                }
            } else if (!linkUrl.startsWith("/") || linkUrl.startsWith("//")) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "링크는 https:// 주소 또는 사이트 내부 경로로 입력해 주세요.");
        }
    }

    private LocalDateTime parseDate(String value, String label) {
        try {
            return LocalDateTime.parse(value);
        } catch (RuntimeException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + "을 선택해 주세요.");
        }
    }

    private BannerCampaign find(long id) {
        return repository.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private ImagePayload image(BannerCampaign campaign) {
        if (campaign.getImage() == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return new ImagePayload(campaign.getImage(), campaign.getImageContentType());
    }

    private ActiveBannerResponse.Item toActiveItem(BannerCampaign campaign) {
        return new ActiveBannerResponse.Item(
                campaign.getId(),
                campaign.getType(),
                campaign.getTitle(),
                campaign.getText(),
                campaign.getLinkUrl(),
                publicImageUrl(campaign));
    }

    /** 그림만 바꿔도 주소가 달라져야 열어 둔 화면이 새 그림을 받는다. */
    private String publicImageUrl(BannerCampaign campaign) {
        if (campaign.getImage() == null) {
            return null;
        }
        return "/api/banners/" + campaign.getId() + "/image?v=" + toEpochMillis(campaign.getUpdatedAt());
    }

    private static long toEpochMillis(LocalDateTime time) {
        return time.atZone(Zone.KST.zoneId()).toInstant().toEpochMilli();
    }

    private int rotationIntervalSeconds() {
        return rotationSettingRepository
                .findById(BannerRotationSetting.SINGLETON_ID)
                .map(BannerRotationSetting::getIntervalSeconds)
                .orElse(DEFAULT_ROTATION_INTERVAL_SECONDS);
    }

    static int rotationIndex(long epochMillis, int intervalSeconds, int campaignCount) {
        return (int) Math.floorMod(Math.floorDiv(epochMillis, intervalSeconds * 1_000L), campaignCount);
    }

    private BannerRotationSettingResponse toRotationSettingResponse(BannerRotationSetting setting) {
        return new BannerRotationSettingResponse(setting.getIntervalSeconds(), true, setting.getUpdatedAt());
    }

    private LocalDateTime earlier(LocalDateTime first, LocalDateTime second) {
        if (first == null) return second;
        if (second == null) return first;
        return first.isBefore(second) ? first : second;
    }

    private BannerCampaignResponse toResponse(BannerCampaign campaign, LocalDateTime now) {
        String status = campaign.getApprovedAt() == null
                ? "DRAFT"
                : campaign.getEndsAt() != null && !campaign.getEndsAt().isAfter(now)
                        ? "ENDED"
                        : campaign.getStartsAt().isAfter(now) ? "SCHEDULED" : "LIVE";
        return new BannerCampaignResponse(
                campaign.getId(),
                campaign.getType(),
                campaign.getTitle(),
                campaign.getText(),
                campaign.getLinkUrl(),
                campaign.getStartsAt(),
                campaign.getEndsAt(),
                status,
                campaign.getUpdatedAt(),
                campaign.getImage() != null,
                campaign.getImageContentType(),
                campaign.getTextScalePercent(),
                campaign.isTextBold());
    }

    private LocalDateTime now() {
        return LocalDateTime.now(Zone.KST.zoneId());
    }

    private String emptyToNull(String value) {
        return value.isEmpty() ? null : value;
    }

    @SuppressWarnings("ArrayRecordComponent")
    public record ImagePayload(byte[] bytes, String contentType) {}

    @SuppressWarnings("ArrayRecordComponent")
    private record DraftValues(
            BannerType type,
            String title,
            String text,
            int textScalePercent,
            boolean textBold,
            String linkUrl,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            byte[] image,
            String imageContentType) {}
}
