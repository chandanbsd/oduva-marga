package org.oduvamarga.classroom;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import jakarta.validation.Valid;

@RestController
class CourseContent {
    enum Kind { LESSON, FILE, LINK, ANNOUNCEMENT }

    record Material(UUID id, Kind kind, String title, String body, String url, UUID fileId,
                    OffsetDateTime calendarAt, OffsetDateTime publishedAt) {
    }

    record PublishMaterial(@NotNull Kind kind, @NotBlank @Size(max = 200) String title,
                           @NotNull @Size(max = 32000) String body, @Size(max = 2048) String url,
                           OffsetDateTime calendarAt) {
    }

    record Meeting(UUID id, String title, String description, OffsetDateTime startsAt,
                   OffsetDateTime endsAt, UUID threadId) {
    }

    record ScheduleMeeting(@NotBlank @Size(max = 200) String title, @NotNull @Size(max = 32000) String description,
                           @NotNull OffsetDateTime startsAt, @NotNull OffsetDateTime endsAt,
                           @NotBlank @Size(max = 80) String zone, @Min(1) @Max(104) int occurrences,
                           @Min(1) @Max(12) int repeatEveryWeeks) {
    }

    private final JdbcClient db;
    private final Accounts accounts;
    private final Courses courses;
    private final CourseFiles files;

    CourseContent(JdbcClient db, Accounts accounts, Courses courses, CourseFiles files) {
        this.db = db;
        this.accounts = accounts;
        this.courses = courses;
        this.files = files;
    }

    @GetMapping("/api/courses/{course}/materials")
    List<Material> materials(@AuthenticationPrincipal OidcUser user, @PathVariable UUID course) {
        courses.workspace(accounts.signedIn(user), course, false);
        return db.sql("select * from materials where course_id = :course order by published_at desc")
                .param("course", course).query(Material.class).list();
    }

    @PostMapping(path = "/api/courses/{course}/materials", consumes = "multipart/form-data")
    @Transactional
    CourseController.Created publish(@AuthenticationPrincipal OidcUser user, @PathVariable UUID course,
                                     @RequestPart("details") @Valid PublishMaterial input,
                                     @RequestPart(value = "file", required = false) MultipartFile file) {
        courses.owned(accounts.signedIn(user), course, true).requireOpen();
        String url = input.kind() == Kind.LINK ? webLink(input.url()) : null;
        UUID fileId = input.kind() == Kind.FILE || file != null ? files.store(file, false) : null;
        UUID id = db.sql("""
                insert into materials (course_id, kind, title, body, url, file_id, calendar_at)
                values (:course, :kind, :title, :body, :url, :file, :calendarAt) returning id
                """).param("course", course).param("kind", input.kind().name()).param("title", input.title().strip())
                .param("body", input.body().strip()).param("url", url).param("file", fileId)
                .param("calendarAt", input.calendarAt()).query(UUID.class).single();
        return new CourseController.Created(id);
    }

    @GetMapping("/api/courses/{course}/materials/{id}/file")
    ResponseEntity<byte[]> download(@AuthenticationPrincipal OidcUser user, @PathVariable UUID course,
                                    @PathVariable UUID id) {
        courses.workspace(accounts.signedIn(user), course, false);
        UUID file = db.sql("select file_id from materials where course_id = :course and id = :id")
                .param("course", course).param("id", id).query(UUID.class).optional().orElseThrow(ApiErrors::notFound);
        return files.download(file);
    }

    @GetMapping("/api/courses/{course}/meetings")
    List<Meeting> meetings(@AuthenticationPrincipal OidcUser user, @PathVariable UUID course) {
        courses.workspace(accounts.signedIn(user), course, false);
        return db.sql("""
                select m.*, t.id as thread_id from meetings m join threads t on t.meeting_id = m.id
                where m.course_id = :course order by m.starts_at
                """).param("course", course).query(Meeting.class).list();
    }

    @PostMapping("/api/courses/{course}/meetings")
    @Transactional
    void schedule(@AuthenticationPrincipal OidcUser user, @PathVariable UUID course,
                  @Valid @RequestBody ScheduleMeeting input) {
        courses.owned(accounts.signedIn(user), course, true).requireOpen();
        if (!input.endsAt().isAfter(input.startsAt())) {
            throw ApiErrors.invalid("The meeting end must be after its start.");
        }
        ZoneId zone;
        try {
            zone = ZoneId.of(input.zone());
        } catch (DateTimeException error) {
            throw ApiErrors.invalid("Choose a valid time zone.");
        }
        ZonedDateTime starts = input.startsAt().atZoneSameInstant(zone);
        ZonedDateTime ends = input.endsAt().atZoneSameInstant(zone);
        for (int occurrence = 0; occurrence < input.occurrences(); occurrence++) {
            long weeks = (long) occurrence * input.repeatEveryWeeks();
            UUID meeting = db.sql("""
                    insert into meetings (course_id, title, description, starts_at, ends_at)
                    values (:course, :title, :description, :starts, :ends) returning id
                    """).param("course", course).param("title", input.title().strip())
                    .param("description", input.description().strip())
                    .param("starts", starts.plusWeeks(weeks).toOffsetDateTime())
                    .param("ends", ends.plusWeeks(weeks).toOffsetDateTime()).query(UUID.class).single();
            db.sql("insert into threads (course_id, scope, meeting_id) values (:course, 'LECTURE', :meeting)")
                    .param("course", course).param("meeting", meeting).update();
        }
    }

    private String webLink(String url) {
        try {
            URI uri = URI.create(url == null ? "" : url.strip());
            if (uri.getHost() != null && ("https".equalsIgnoreCase(uri.getScheme())
                    || "http".equalsIgnoreCase(uri.getScheme()))) {
                return uri.toASCIIString();
            }
        } catch (IllegalArgumentException ignored) {
            // Report malformed and disallowed URLs alike.
        }
        throw ApiErrors.invalid("Enter a valid HTTP or HTTPS link.");
    }
}
