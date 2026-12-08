package org.oduvamarga.classroom;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/courses/{course}/conversations")
class Conversations {
    enum Scope { COURSE, LECTURE, ASSIGNMENT, SUBMISSION }

    record Thread(UUID id, Scope scope, String title, OffsetDateTime lastActivity, boolean unread) {
    }

    record Message(long id, UUID authorId, String author, String body, OffsetDateTime sentAt) {
    }

    record Discussion(Thread thread, List<Message> messages, boolean hasEarlier) {
    }

    record Post(@NotBlank @Size(max = 12000) String body) {
    }

    record Read(@Min(1) long through) {
    }

    private static final int PAGE_SIZE = 60;
    private static final String THREADS = """
            select t.id, t.scope,
                   case when t.scope = 'COURSE' then 'General course discussion'
                        when t.scope = 'SUBMISSION' and :instructor then a.title || ' · ' || p.name
                        else coalesce(m.title, a.title) end as title,
                   activity.sent_at as last_activity,
                   exists(select 1 from messages message
                          where message.thread_id = t.id and message.author_id <> :actor
                            and message.id > coalesce(r.last_message_id, 0)) as unread
            from threads t
            left join meetings m on m.id = t.meeting_id
            left join attempts s on s.id = t.attempt_id
            left join assessments a on a.id = coalesce(t.assessment_id, s.assessment_id)
            left join profiles p on p.id = s.student_id
            left join thread_reads r on r.thread_id = t.id and r.profile_id = :actor
            left join lateral (
                select sent_at from messages where thread_id = t.id order by id desc limit 1
            ) activity on true
            where t.course_id = :course and (s.id is null or :instructor or s.student_id = :actor)
            """;

    private final Accounts accounts;
    private final Courses courses;
    private final JdbcClient db;

    Conversations(Accounts accounts, Courses courses, JdbcClient db) {
        this.accounts = accounts;
        this.courses = courses;
        this.db = db;
    }

    @GetMapping
    List<Thread> list(@AuthenticationPrincipal OidcUser principal, @PathVariable UUID course) {
        Accounts.Profile actor = accounts.signedIn(principal);
        Courses.Course workspace = courses.workspace(actor, course, false);
        return threads(actor, workspace, "order by last_activity desc nulls last, t.scope, title, t.id")
                .query(Thread.class).list();
    }

    @GetMapping("/{thread}")
    Discussion open(@AuthenticationPrincipal OidcUser principal, @PathVariable UUID course, @PathVariable UUID thread,
                    @RequestParam(required = false) Long before) {
        Accounts.Profile actor = accounts.signedIn(principal);
        Courses.Course workspace = courses.workspace(actor, course, false);
        Thread accessible = find(actor, workspace, thread);
        List<Message> messages = db.sql("""
                select m.id, m.author_id, p.name as author, m.body, m.sent_at
                from messages m join profiles p on p.id = m.author_id
                where m.thread_id = :thread and m.id < :before order by m.id desc limit :limit
                """).param("thread", thread).param("before", before == null ? Long.MAX_VALUE : before)
                .param("limit", PAGE_SIZE + 1).query(Message.class).list();
        boolean earlier = messages.size() > PAGE_SIZE;
        var chronological = new ArrayList<>(messages.subList(0, Math.min(PAGE_SIZE, messages.size())));
        Collections.reverse(chronological);
        return new Discussion(accessible, chronological, earlier);
    }

    @PostMapping("/{thread}/messages")
    @Transactional
    void send(@AuthenticationPrincipal OidcUser principal, @PathVariable UUID course, @PathVariable UUID thread,
              @Valid @RequestBody Post input) {
        Accounts.Profile actor = accounts.signedIn(principal);
        Courses.Course workspace = courses.workspace(actor, course, true);
        Thread discussion = find(actor, workspace, thread);
        if (!workspace.owns(actor) || discussion.scope() != Scope.SUBMISSION) {
            workspace.requireOpen();
        }
        db.sql("select id from threads where id = :thread for update").param("thread", thread).query(UUID.class).single();
        db.sql("insert into messages (thread_id, author_id, body) values (:thread, :actor, :body)")
                .param("thread", thread).param("actor", actor.id()).param("body", input.body().strip()).update();
    }

    @PostMapping("/{thread}/read")
    void markRead(@AuthenticationPrincipal OidcUser principal, @PathVariable UUID course, @PathVariable UUID thread,
                  @Valid @RequestBody Read input) {
        Accounts.Profile actor = accounts.signedIn(principal);
        find(actor, courses.workspace(actor, course, false), thread);
        db.sql("""
                insert into thread_reads (thread_id, profile_id, last_message_id)
                select thread_id, :actor, id from messages where thread_id = :thread and id = :message
                on conflict (thread_id, profile_id) do update
                    set last_message_id = greatest(thread_reads.last_message_id, excluded.last_message_id)
                """).param("actor", actor.id()).param("thread", thread).param("message", input.through()).update();
    }

    private Thread find(Accounts.Profile actor, Courses.Course workspace, UUID thread) {
        return threads(actor, workspace, "and t.id = :thread").param("thread", thread).query(Thread.class)
                .optional().orElseThrow(ApiErrors::notFound);
    }

    private JdbcClient.StatementSpec threads(Accounts.Profile actor, Courses.Course workspace, String condition) {
        return db.sql(THREADS + condition).param("course", workspace.id())
                .param("actor", actor.id()).param("instructor", workspace.owns(actor));
    }
}
