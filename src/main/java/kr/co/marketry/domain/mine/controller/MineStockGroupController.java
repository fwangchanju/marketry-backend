package kr.co.marketry.domain.mine.controller;

import jakarta.validation.Valid;
import java.util.Map;
import kr.co.marketry.domain.mine.dto.AliasRequest;
import kr.co.marketry.domain.mine.dto.BulkAssignRequest;
import kr.co.marketry.domain.mine.dto.BulkAssignResponse;
import kr.co.marketry.domain.mine.dto.BulkUnassignRequest;
import kr.co.marketry.domain.mine.dto.ClassificationUploadRequest;
import kr.co.marketry.domain.mine.dto.ClassificationUploadResponse;
import kr.co.marketry.domain.mine.dto.GroupIdRequest;
import kr.co.marketry.domain.mine.dto.StockGroupListItem;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.service.MineStockGroupService;
import kr.co.marketry.domain.view.dto.SnapshotResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RequestMapping({"/api/mine/stock-groups", "/api/mine/stock-sectors", "/api/custom/stock-sectors"})
@RestController
@RequiredArgsConstructor
public class MineStockGroupController {

    private final MineStockGroupService mineStockGroupService;

    @GetMapping
    public SnapshotResponse<StockGroupListItem> getStockGroups() {
        return mineStockGroupService.getStockGroups();
    }

    @GetMapping("/assignments")
    public Map<String, Long> getAssignments(@RequestParam(defaultValue = "KOREA") ClassificationMarket market) {
        return mineStockGroupService.getAssignments(market);
    }

    @PutMapping("/{stockCode}")
    public void assign(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market,
            @PathVariable String stockCode,
            @RequestBody @Valid GroupIdRequest request) {
        mineStockGroupService.assign(market, stockCode, request.groupId());
    }

    @PatchMapping("/bulk")
    public BulkAssignResponse bulkAssign(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market,
            @RequestBody @Valid BulkAssignRequest request) {
        return mineStockGroupService.bulkAssign(market, request.stockCodes(), request.groupId());
    }

    /** 종목을 내 기준 분류에서 뺀다(화면의 대분류 "(없음)"). */
    @DeleteMapping("/{stockCode}")
    public void unassign(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market, @PathVariable String stockCode) {
        mineStockGroupService.unassign(market, stockCode);
    }

    @PostMapping("/bulk-unassign")
    public BulkAssignResponse bulkUnassign(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market,
            @RequestBody @Valid BulkUnassignRequest request) {
        return mineStockGroupService.bulkUnassign(market, request.stockCodes());
    }

    @PostMapping("/upload")
    public ClassificationUploadResponse upload(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market,
            @RequestBody @Valid ClassificationUploadRequest request) {
        return mineStockGroupService.uploadClassification(market, request);
    }

    @PatchMapping("/{stockCode}/alias")
    public void updateAlias(@PathVariable String stockCode, @RequestBody @Valid AliasRequest request) {
        mineStockGroupService.updateAlias(stockCode, request.alias());
    }
}
