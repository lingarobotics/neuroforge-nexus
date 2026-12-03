package com.neuroforge.nexus.api;

import com.neuroforge.nexus.api.ApiModels.ApiResponse;
import com.neuroforge.nexus.service.NoticeTerminationService;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/internal/notices")
public class NoticeTerminationController {
    private final NoticeTerminationService terminations;

    public NoticeTerminationController(NoticeTerminationService terminations) {
        this.terminations = terminations;
    }

    @PostMapping("/terminate-due")
    @PreAuthorize("@noticeTimerAuthorization.isScheduler(authentication)")
    public ApiResponse<NoticeTerminationService.RunResult> terminateDueEmployees() {
        return new ApiResponse<>(
                true,
                "Due notice-period terminations processed",
                terminations.terminateDueEmployees(),
                Instant.now().toString(),
                UUID.randomUUID().toString());
    }
}
