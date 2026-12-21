package com.yiqilai.volunteer.controller;

import com.yiqilai.volunteer.common.ApiResponse;
import com.yiqilai.volunteer.common.BusinessException;
import com.yiqilai.volunteer.common.ErrorCode;
import com.yiqilai.volunteer.common.PageResult;
import com.yiqilai.volunteer.dto.CertificateDtos.*;
import com.yiqilai.volunteer.entity.CertificateApplication;
import com.yiqilai.volunteer.security.AuthPrincipal;
import com.yiqilai.volunteer.security.CurrentUser;
import com.yiqilai.volunteer.service.CertificateService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@RestController
@RequestMapping("/api/v1")
public class CertificateController {
    private final CertificateService certificateService;
    /** 匿名核验的轻量固定窗口限流：每来源每分钟 30 次。 */
    private final ConcurrentHashMap<String, int[]> verifyWindows = new ConcurrentHashMap<>();

    public CertificateController(CertificateService certificateService) {
        this.certificateService = certificateService;
    }

    @PostMapping("/me/certificates")
    public ResponseEntity<ApiResponse<CertificateView>> apply(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                              @Valid @RequestBody ApplyRequest req) {
        if (idempotencyKey == null || idempotencyKey.length() < 8 || idempotencyKey.length() > 64) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "缺少有效的 Idempotency-Key 请求头（8–64 个字符）");
        }
        long userId = CurrentUser.id();
        CertificateApplication app = certificateService.apply(userId, req.periodStart(), req.periodEnd(), req.purpose(), idempotencyKey);
        CertificateView view = certificateService.getMine(userId, app.getId());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(view));
    }

    @GetMapping("/me/certificates")
    public ApiResponse<PageResult<CertificateView>> mine(@RequestParam(required = false) String status,
                                                         @RequestParam(defaultValue = "1") int page,
                                                         @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(certificateService.listMine(CurrentUser.id(), status, page, size));
    }

    @GetMapping("/me/certificates/{id}")
    public ApiResponse<CertificateView> getMine(@PathVariable long id) {
        return ApiResponse.ok(certificateService.getMine(CurrentUser.id(), id));
    }

    @PostMapping("/me/certificates/{id}/withdraw")
    public ApiResponse<CertificateView> withdraw(@PathVariable long id) {
        long userId = CurrentUser.id();
        certificateService.withdraw(userId, id);
        return ApiResponse.ok(certificateService.getMine(userId, id));
    }

    @GetMapping("/certificates/verify/{verificationCode}")
    public ApiResponse<VerifyResult> verify(@PathVariable String verificationCode, HttpServletRequest request) {
        checkVerifyRate(request);
        return ApiResponse.ok(certificateService.verify(verificationCode));
    }

    private void checkVerifyRate(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip != null && !ip.isBlank()) ip = ip.split(",")[0].trim(); else ip = request.getRemoteAddr();
        long minute = System.currentTimeMillis() / 60000;
        int[] window = verifyWindows.computeIfAbsent(ip == null ? "unknown" : ip, k -> new int[]{(int) minute, 0});
        synchronized (window) {
            if (window[0] != minute) { window[0] = (int) minute; window[1] = 0; }
            if (++window[1] > 30) throw new BusinessException(ErrorCode.RATE_LIMITED);
        }
        if (verifyWindows.size() > 10000) verifyWindows.clear();
    }

    @GetMapping("/admin/certificates")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<PageResult<CertificateView>> adminList(@RequestParam(required = false) String status,
                                                              @RequestParam(required = false) String keyword,
                                                              @RequestParam(required = false) Long volunteerId,
                                                              @RequestParam(defaultValue = "1") int page,
                                                              @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(certificateService.adminList(status, keyword, volunteerId, page, size));
    }

    @PostMapping("/admin/certificates/{id}/review")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<CertificateView> review(@PathVariable long id, @Valid @RequestBody ReviewRequest req) {
        AuthPrincipal p = CurrentUser.get();
        certificateService.review(p.userId(), id, req.decision(), req.comment());
        return ApiResponse.ok(certificateService.getForAdmin(id));
    }
}
