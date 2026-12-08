package org.oduvamarga.classroom;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class CourseController {
    record Created(UUID id) {
    }

    private final Courses courses;
    private final Accounts accounts;

    CourseController(Courses courses, Accounts accounts) {
        this.courses = courses;
        this.accounts = accounts;
    }

    @GetMapping("/api/catalog")
    List<Courses.Summary> catalog(@AuthenticationPrincipal OidcUser user) {
        return courses.catalog(accounts.signedIn(user));
    }

    @GetMapping("/api/my-courses")
    List<Courses.Summary> mine(@AuthenticationPrincipal OidcUser user) {
        return courses.mine(accounts.signedIn(user));
    }

    @GetMapping("/api/course-approvals")
    List<Courses.Summary> queue(@AuthenticationPrincipal OidcUser user) {
        return courses.approvalQueue(accounts.signedIn(user));
    }

    @PostMapping("/api/courses")
    Created propose(@AuthenticationPrincipal OidcUser user, @Valid @RequestBody Courses.Proposal proposal) {
        return new Created(courses.propose(accounts.signedIn(user), proposal));
    }

    @PostMapping("/api/course-approvals/{id}")
    void decide(@AuthenticationPrincipal OidcUser user, @PathVariable UUID id,
                @Valid @RequestBody Courses.Review review) {
        courses.decide(accounts.signedIn(user), id, review.decision());
    }

    @GetMapping("/api/courses/{id}")
    Courses.Course course(@AuthenticationPrincipal OidcUser user, @PathVariable UUID id) {
        return courses.workspace(accounts.signedIn(user), id, false);
    }

    @PutMapping("/api/courses/{id}")
    void edit(@AuthenticationPrincipal OidcUser user, @PathVariable UUID id,
              @Valid @RequestBody Courses.Details details) {
        courses.editDetails(accounts.signedIn(user), id, details);
    }

    @PostMapping("/api/courses/{id}/archive")
    void archive(@AuthenticationPrincipal OidcUser user, @PathVariable UUID id) {
        courses.archive(accounts.signedIn(user), id);
    }

    @PostMapping("/api/courses/{id}/enrollments")
    void enroll(@AuthenticationPrincipal OidcUser user, @PathVariable UUID id) {
        courses.requestEnrollment(accounts.signedIn(user), id);
    }

    @GetMapping("/api/courses/{id}/enrollments")
    List<Courses.Enrollment> enrollments(@AuthenticationPrincipal OidcUser user, @PathVariable UUID id) {
        return courses.enrollments(accounts.signedIn(user), id);
    }

    @PostMapping("/api/courses/{id}/enrollments/{student}")
    void decideEnrollment(@AuthenticationPrincipal OidcUser user, @PathVariable UUID id, @PathVariable UUID student,
                          @Valid @RequestBody Courses.Review review) {
        courses.decideEnrollment(accounts.signedIn(user), id, student, review.decision());
    }
}
