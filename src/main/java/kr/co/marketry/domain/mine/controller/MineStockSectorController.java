package kr.co.marketry.domain.mine.controller;

import jakarta.validation.Valid;
import java.util.Map;
import kr.co.marketry.domain.mine.dto.AliasRequest;
import kr.co.marketry.domain.mine.dto.BulkAssignRequest;
import kr.co.marketry.domain.mine.dto.BulkAssignResponse;
import kr.co.marketry.domain.mine.dto.BulkUnassignRequest;
import kr.co.marketry.domain.mine.dto.ClassificationUploadRequest;
import kr.co.marketry.domain.mine.dto.ClassificationUploadResponse;
import kr.co.marketry.domain.mine.dto.SectorIdRequest;
import kr.co.marketry.domain.mine.dto.StockSectorListItem;
import kr.co.marketry.domain.mine.enums.ClassificationMarket;
import kr.co.marketry.domain.mine.service.MineStockSectorService;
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

@RequestMapping({"/api/mine/stock-sectors", "/api/custom/stock-sectors"})
@RestController
@RequiredArgsConstructor
public class MineStockSectorController {

    private final MineStockSectorService mineStockSectorService;

    @GetMapping
    public SnapshotResponse<StockSectorListItem> getStockSectors() {
        return mineStockSectorService.getStockSectors();
    }

    @GetMapping("/assignments")
    public Map<String, Long> getAssignments(@RequestParam(defaultValue = "KOREA") ClassificationMarket market) {
        return mineStockSectorService.getAssignments(market);
    }

    @PutMapping("/{stockCode}")
    public void assign(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market,
            @PathVariable String stockCode,
            @RequestBody @Valid SectorIdRequest request) {
        mineStockSectorService.assign(market, stockCode, request.sectorId());
    }

    @PatchMapping("/bulk")
    public BulkAssignResponse bulkAssign(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market,
            @RequestBody @Valid BulkAssignRequest request) {
        return mineStockSectorService.bulkAssign(market, request.stockCodes(), request.sectorId());
    }

    /** 종목을 내 기준 분류에서 뺀다(화면의 대분류 "(없음)"). */
    @DeleteMapping("/{stockCode}")
    public void unassign(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market, @PathVariable String stockCode) {
        mineStockSectorService.unassign(market, stockCode);
    }

    @PostMapping("/bulk-unassign")
    public BulkAssignResponse bulkUnassign(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market,
            @RequestBody @Valid BulkUnassignRequest request) {
        return mineStockSectorService.bulkUnassign(market, request.stockCodes());
    }

    @PostMapping("/upload")
    public ClassificationUploadResponse upload(
            @RequestParam(defaultValue = "KOREA") ClassificationMarket market,
            @RequestBody @Valid ClassificationUploadRequest request) {
        return mineStockSectorService.uploadClassification(market, request);
    }

    @PatchMapping("/{stockCode}/alias")
    public void updateAlias(@PathVariable String stockCode, @RequestBody @Valid AliasRequest request) {
        mineStockSectorService.updateAlias(stockCode, request.alias());
    }
}
