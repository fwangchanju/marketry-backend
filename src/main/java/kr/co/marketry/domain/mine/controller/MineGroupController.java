package kr.co.marketry.domain.mine.controller;

import jakarta.validation.Valid;
import java.time.LocalDateTime;
import java.util.List;
import kr.co.marketry.domain.mine.dto.CreateGroupRequest;
import kr.co.marketry.domain.mine.dto.GroupDeletePreview;
import kr.co.marketry.domain.mine.dto.GroupItem;
import kr.co.marketry.domain.mine.dto.GroupNameRequest;
import kr.co.marketry.domain.mine.dto.ReparentRequest;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.service.MineGroupService;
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

@RequestMapping({"/api/mine/groups", "/api/mine/sectors", "/api/custom/sectors"})
@RestController
@RequiredArgsConstructor
public class MineGroupController {

    private final MineGroupService mineGroupService;

    @GetMapping
    public List<GroupItem> getGroups(@RequestParam(defaultValue = "KOREA") ClassificationMarket market) {
        return mineGroupService.getGroups(market);
    }

    @GetMapping("/edited-at")
    public EditedAt getEditedAt(@RequestParam(defaultValue = "KOREA") ClassificationMarket market) {
        return new EditedAt(mineGroupService.findEditedAt(market));
    }

    public record EditedAt(LocalDateTime editedAt) {}

    @DeleteMapping
    public void reset(@RequestParam(defaultValue = "KOREA") ClassificationMarket market) {
        mineGroupService.reset(market);
    }

    @PostMapping
    public GroupItem create(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market,
            @RequestBody @Valid CreateGroupRequest request) {
        if (request.parentId() == null) {
            return mineGroupService.createParent(market, request.name());
        }
        return mineGroupService.createChild(market, request.name(), request.parentId());
    }

    @PatchMapping("/{id}/name")
    public void rename(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market,
            @PathVariable Long id,
            @RequestBody @Valid GroupNameRequest request) {
        mineGroupService.rename(market, id, request.name());
    }

    @PatchMapping("/{id}/parent")
    public void reparent(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market,
            @PathVariable Long id,
            @RequestBody ReparentRequest request) {
        mineGroupService.reparent(market, id, request.parentId());
    }

    @GetMapping("/{id}/delete-preview")
    public GroupDeletePreview deletePreview(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market, @PathVariable Long id) {
        return mineGroupService.deletePreview(market, id);
    }

    /** expectedMoveCount는 미리보기에서 확인한 이동 종목 수다. 지금 수와 다르면 삭제하지 않고 409로 다시 확인하게 한다. */
    @DeleteMapping("/{id}")
    public void delete(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market,
            @PathVariable Long id,
            @RequestParam int expectedMoveCount) {
        mineGroupService.delete(market, id, expectedMoveCount);
    }
}
