package com.campusflow.showcase;

import com.campusflow.account.SessionGuard;
import com.campusflow.showcase.ShowcaseDtos.PageShowcaseProjectDTO;
import com.campusflow.showcase.ShowcaseDtos.ShowcaseCategoryDTO;
import com.campusflow.showcase.ShowcaseDtos.ShowcaseConsentRequest;
import com.campusflow.showcase.ShowcaseDtos.ShowcaseManagementDTO;
import com.campusflow.showcase.ShowcaseDtos.ShowcaseProjectDTO;
import com.campusflow.showcase.ShowcaseDtos.ShowcaseRecommendRequest;
import com.campusflow.showcase.ShowcaseDtos.ShowcaseVersionRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Anonymous showcase endpoints plus the authenticated publication workflow. */
@RestController
public class ShowcaseResource {

    private static final CacheControl PUBLIC_CACHE = CacheControl.maxAge(Duration.ofSeconds(30)).cachePublic();

    private final ShowcasePublicService publicService;
    private final ShowcaseService service;
    private final SessionGuard sessions;

    public ShowcaseResource(ShowcasePublicService publicService, ShowcaseService service, SessionGuard sessions) {
        this.publicService = publicService;
        this.service = service;
        this.sessions = sessions;
    }

    @GetMapping("/api/public/showcase")
    public ResponseEntity<PageShowcaseProjectDTO> list(
        @RequestParam(defaultValue = "0") @Min(0) int page,
        @RequestParam(defaultValue = "12") @Min(1) @Max(ShowcasePublicService.MAX_PAGE_SIZE) int size,
        @RequestParam(required = false) @Positive Long categoryId,
        @RequestParam(required = false) @Size(max = 100) String q
    ) {
        return ResponseEntity.ok()
            .cacheControl(PUBLIC_CACHE)
            .body(publicService.list(page, size, categoryId, q));
    }

    @GetMapping("/api/public/showcase/categories")
    public ResponseEntity<List<ShowcaseCategoryDTO>> categories() {
        return ResponseEntity.ok().cacheControl(PUBLIC_CACHE).body(publicService.categories());
    }

    @GetMapping("/api/public/showcase/{projectId}")
    public ResponseEntity<ShowcaseProjectDTO> detail(@PathVariable @Min(1) long projectId) {
        return ResponseEntity.ok().cacheControl(PUBLIC_CACHE).body(publicService.get(projectId));
    }

    @GetMapping("/api/projects/{projectId}/showcase")
    public ShowcaseManagementDTO management(@PathVariable @Min(1) long projectId) {
        return service.get(sessions.currentActor(), projectId);
    }

    @PostMapping("/api/projects/{projectId}/showcase/recommend")
    public ShowcaseManagementDTO recommend(@PathVariable @Min(1) long projectId, @Valid @RequestBody ShowcaseRecommendRequest request) {
        return service.recommend(sessions.currentActor(), projectId, request);
    }

    @PostMapping("/api/projects/{projectId}/showcase/consent")
    public ShowcaseManagementDTO consent(@PathVariable @Min(1) long projectId, @Valid @RequestBody ShowcaseConsentRequest request) {
        return service.consent(sessions.currentActor(), projectId, request);
    }

    @PostMapping("/api/projects/{projectId}/showcase/publish")
    public ShowcaseManagementDTO publish(@PathVariable @Min(1) long projectId, @Valid @RequestBody ShowcaseVersionRequest request) {
        return service.publish(sessions.currentActor(), projectId, request.expectedVersion());
    }

    @PostMapping("/api/projects/{projectId}/showcase/hide")
    public ShowcaseManagementDTO hide(@PathVariable @Min(1) long projectId, @Valid @RequestBody ShowcaseVersionRequest request) {
        return service.hide(sessions.currentActor(), projectId, request.expectedVersion());
    }
}
