package kr.co.marketry.domain.mine.controller;

import jakarta.validation.Valid;
import java.time.LocalDateTime;
import java.util.List;
import kr.co.marketry.domain.mine.dto.CreateSectorRequest;
import kr.co.marketry.domain.mine.dto.ReparentRequest;
import kr.co.marketry.domain.mine.dto.SectorDeletePreview;
import kr.co.marketry.domain.mine.dto.SectorItem;
import kr.co.marketry.domain.mine.dto.SectorNameRequest;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.service.MineSectorService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RequestMapping({"/api/mine/sectors", "/api/custom/sectors"})
@RestController
@RequiredArgsConstructor
public class MineSectorController {

    private final MineSectorService mineSectorService;

    @GetMapping
    public List<SectorItem> getSectors(@RequestParam(defaultValue = "KOREA") ClassificationMarket market) {
        return mineSectorService.getSectors(market);
    }

    @GetMapping("/edited-at")
    public EditedAt getEditedAt(@RequestParam(defaultValue = "KOREA") ClassificationMarket market) {
        return new EditedAt(mineSectorService.findEditedAt(market));
    }

    public record EditedAt(LocalDateTime editedAt) {}

    @DeleteMapping
    public void reset(@RequestParam(defaultValue = "KOREA") ClassificationMarket market) {
        mineSectorService.reset(market);
    }

    @PostMapping
    public SectorItem create(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market,
            @RequestBody @Valid CreateSectorRequest request) {
        if (request.parentId() == null) {
            return mineSectorService.createParent(market, request.name());
        }
        return mineSectorService.createChild(market, request.name(), request.parentId());
    }

    @PatchMapping("/{id}/name")
    public void rename(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market,
            @PathVariable Long id,
            @RequestBody @Valid SectorNameRequest request) {
        mineSectorService.rename(market, id, request.name());
    }

    @PatchMapping("/{id}/parent")
    public void reparent(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market,
            @PathVariable Long id,
            @RequestBody ReparentRequest request) {
        mineSectorService.reparent(market, id, request.parentId());
    }

    @GetMapping("/{id}/delete-preview")
    public SectorDeletePreview deletePreview(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market, @PathVariable Long id) {
        return mineSectorService.deletePreview(market, id);
    }

    /** expectedMoveCount는 미리보기에서 확인한 이동 종목 수다. 지금 수와 다르면 삭제하지 않고 409로 다시 확인하게 한다. */
    @DeleteMapping("/{id}")
    public void delete(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market,
            @PathVariable Long id,
            @RequestParam int expectedMoveCount) {
        mineSectorService.delete(market, id, expectedMoveCount);
    }
}
