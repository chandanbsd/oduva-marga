package org.oduvamarga.classroom;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/courses/{course}/assessments")
class AssessmentController {
    private final Accounts accounts;
    private final Assessments assessments;
    private final Attempts attempts;

    AssessmentController(Accounts accounts, Assessments assessments, Attempts attempts) {
        this.accounts = accounts;
        this.assessments = assessments;
        this.attempts = attempts;
    }

    @GetMapping
    List<Assessments.Assessment> index(@AuthenticationPrincipal OidcUser user, @PathVariable UUID course) {
        return assessments.list(accounts.signedIn(user), course);
    }

    @PostMapping(consumes = "multipart/form-data")
    CourseController.Created publish(@AuthenticationPrincipal OidcUser user, @PathVariable UUID course,
                                     @Valid @RequestPart("details") Assessments.Publish input,
                                     @RequestPart(value = "file", required = false) MultipartFile prompt) {
        return new CourseController.Created(assessments.publish(accounts.signedIn(user), course, input, prompt));
    }

    @GetMapping("/{assessment}")
    Assessments.Assessment detail(@AuthenticationPrincipal OidcUser user, @PathVariable UUID course,
                                  @PathVariable UUID assessment) {
        return assessments.detail(accounts.signedIn(user), course, assessment);
    }

    @GetMapping("/{assessment}/questions")
    List<Assessments.Question> questions(@AuthenticationPrincipal OidcUser user, @PathVariable UUID course,
                                         @PathVariable UUID assessment) {
        return assessments.previewQuestions(accounts.signedIn(user), course, assessment);
    }

    @GetMapping("/{assessment}/prompt")
    ResponseEntity<byte[]> prompt(@AuthenticationPrincipal OidcUser user, @PathVariable UUID course,
                                  @PathVariable UUID assessment) {
        return assessments.prompt(accounts.signedIn(user), course, assessment);
    }

    @GetMapping("/{assessment}/attempt")
    ResponseEntity<Attempts.View> current(@AuthenticationPrincipal OidcUser user, @PathVariable UUID course,
                                          @PathVariable UUID assessment) {
        return attempts.current(accounts.signedIn(user), course, assessment)
                .map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/{assessment}/attempt")
    Attempts.View start(@AuthenticationPrincipal OidcUser user, @PathVariable UUID course,
                        @PathVariable UUID assessment) {
        return attempts.start(accounts.signedIn(user), course, assessment);
    }

    @PutMapping("/{assessment}/attempt")
    Attempts.View save(@AuthenticationPrincipal OidcUser user, @PathVariable UUID course, @PathVariable UUID assessment,
                       @Valid @RequestBody Attempts.Draft draft) {
        return attempts.save(accounts.signedIn(user), course, assessment, draft, false);
    }

    @PostMapping("/{assessment}/attempt/submit")
    Attempts.View submit(@AuthenticationPrincipal OidcUser user, @PathVariable UUID course, @PathVariable UUID assessment,
                         @Valid @RequestBody Attempts.Draft draft) {
        return attempts.save(accounts.signedIn(user), course, assessment, draft, true);
    }

    @PutMapping(path = "/{assessment}/attempt/pdf", consumes = "multipart/form-data")
    Attempts.View upload(@AuthenticationPrincipal OidcUser user, @PathVariable UUID course, @PathVariable UUID assessment,
                         @RequestPart("file") MultipartFile file, @RequestPart("version") int version) {
        return attempts.upload(accounts.signedIn(user), course, assessment, version, file);
    }

    @GetMapping("/{assessment}/submissions")
    List<Attempts.Summary> submissions(@AuthenticationPrincipal OidcUser user, @PathVariable UUID course,
                                       @PathVariable UUID assessment) {
        return attempts.submissions(accounts.signedIn(user), course, assessment);
    }

    @GetMapping("/{assessment}/submissions/{attempt}")
    Attempts.View review(@AuthenticationPrincipal OidcUser user, @PathVariable UUID course,
                         @PathVariable UUID assessment, @PathVariable UUID attempt) {
        return attempts.review(accounts.signedIn(user), course, assessment, attempt);
    }

    @PutMapping("/{assessment}/submissions/{attempt}/grade")
    Attempts.View grade(@AuthenticationPrincipal OidcUser user, @PathVariable UUID course, @PathVariable UUID assessment,
                        @PathVariable UUID attempt, @Valid @RequestBody Attempts.Grade grade) {
        return attempts.grade(accounts.signedIn(user), course, assessment, attempt, grade);
    }

    @GetMapping("/{assessment}/submissions/{attempt}/pdf")
    ResponseEntity<byte[]> pdf(@AuthenticationPrincipal OidcUser user, @PathVariable UUID course,
                               @PathVariable UUID assessment, @PathVariable UUID attempt) {
        return attempts.download(accounts.signedIn(user), course, assessment, attempt);
    }
}
