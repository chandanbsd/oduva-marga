package org.oduvamarga.classroom;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
class Attempts {
    enum State { DRAFT, PENDING_GRADING, AWAITING_REVIEW, READY, PUBLISHED }

    record Attempt(UUID id, UUID assessmentId, UUID studentId, State state, int version,
                   OffsetDateTime startedAt, OffsetDateTime cutoffAt, OffsetDateTime savedAt,
                   OffsetDateTime endedAt, OffsetDateTime publishedAt, UUID pdfFileId,
                   BigDecimal totalMarks, String feedback) {
        boolean expired(OffsetDateTime now) {
            return cutoffAt != null && !now.isBefore(cutoffAt);
        }
    }

    record Answer(UUID questionId, List<String> response, BigDecimal marks) {
    }

    record View(UUID id, State state, int version, OffsetDateTime startedAt, OffsetDateTime cutoffAt,
                OffsetDateTime savedAt, OffsetDateTime endedAt, OffsetDateTime publishedAt, OffsetDateTime serverTime,
                String instructions, String pdfName, UUID threadId, List<Assessments.Question> questions,
                List<Answer> answers, BigDecimal totalMarks, String feedback) {
    }

    record Summary(UUID id, String name, State state, OffsetDateTime endedAt, BigDecimal totalMarks) {
    }

    record Draft(@Min(0) int version, @NotNull @Size(max = 100)
                 Map<UUID, @NotNull @Size(max = 20) List<@NotNull @Size(max = 12000) String>> answers) {
    }

    record Grade(@NotNull @Size(max = 100) Map<UUID, @NotNull @Digits(integer = 8, fraction = 2) BigDecimal> marks,
                 @Digits(integer = 8, fraction = 2) BigDecimal pdfMarks,
                 @NotNull @Size(max = 16000) String feedback, boolean publish) {
    }

    private final JdbcClient db;
    private final Courses courses;
    private final Assessments assessments;
    private final CourseFiles files;

    Attempts(JdbcClient db, Courses courses, Assessments assessments, CourseFiles files) {
        this.db = db;
        this.courses = courses;
        this.assessments = assessments;
        this.files = files;
    }

    Optional<View> current(Accounts.Profile actor, UUID course, UUID assessmentId) {
        actor.require(Accounts.Role.STUDENT);
        courses.workspace(actor, course, false);
        Assessments.Assessment assessment = assessments.find(course, assessmentId);
        return studentAttempt(actor, assessmentId, false).map(attempt -> view(assessment, attempt, false));
    }

    @Transactional
    View start(Accounts.Profile actor, UUID course, UUID assessmentId) {
        actor.require(Accounts.Role.STUDENT);
        Courses.Course workspace = courses.workspace(actor, course, true);
        Assessments.Assessment assessment = assessments.find(course, assessmentId);
        Optional<Attempt> existing = studentAttempt(actor, assessmentId, false);
        if (existing.isPresent()) {
            return view(assessment, existing.get(), false);
        }
        workspace.requireOpen();
        OffsetDateTime now = now();
        if ((assessment.opensAt() != null && now.isBefore(assessment.opensAt()))
                || (assessment.closesAt() != null && !now.isBefore(assessment.closesAt()))) {
            throw ApiErrors.conflict("This assessment is outside its availability window.");
        }
        OffsetDateTime cutoff = assessment.closesAt();
        if (assessment.durationMinutes() != null) {
            OffsetDateTime durationEnd = now.plusMinutes(assessment.durationMinutes());
            if (cutoff == null || durationEnd.isBefore(cutoff)) {
                cutoff = durationEnd;
            }
        }
        Optional<UUID> inserted = db.sql("""
                insert into attempts (assessment_id, student_id, state, started_at, cutoff_at)
                values (:assessment, :student, 'DRAFT', :now, :cutoff)
                on conflict (assessment_id, student_id) do nothing returning id
                """).param("assessment", assessmentId).param("student", actor.id())
                .param("now", now).param("cutoff", cutoff).query(UUID.class).optional();
        inserted.ifPresent(id -> db.sql("""
                insert into threads (course_id, scope, attempt_id) values (:course, 'SUBMISSION', :attempt)
                """).param("course", course).param("attempt", id).update());
        return view(assessment, studentAttempt(actor, assessmentId, false).orElseThrow(), false);
    }

    @Transactional
    View save(Accounts.Profile actor, UUID course, UUID assessmentId, Draft draft, boolean submit) {
        actor.require(Accounts.Role.STUDENT);
        Courses.Course workspace = courses.workspace(actor, course, true);
        Assessments.Assessment assessment = assessments.find(course, assessmentId);
        Attempt attempt = studentAttempt(actor, assessmentId, true).orElseThrow(ApiErrors::notFound);
        if (attempt.state() != State.DRAFT) {
            return view(assessment, attempt, false);
        }
        OffsetDateTime now = now();
        if (attempt.expired(now)) {
            finish(assessment, attempt, attempt.cutoffAt());
            return view(assessment, find(assessmentId, attempt.id(), false), false);
        }
        workspace.requireOpen();
        checkVersion(attempt, draft.version());
        if (assessment.format() == Assessments.Format.PDF && submit && attempt.pdfFileId() == null) {
            throw ApiErrors.invalid("Save a PDF before submitting this attempt.");
        }
        saveAnswers(attempt, assessments.questions(assessmentId), draft.answers());
        touchDraft(attempt, now, attempt.pdfFileId());
        if (submit) {
            finish(assessment, attempt, now);
        }
        return view(assessment, find(assessmentId, attempt.id(), false), false);
    }

    @Transactional
    View upload(Accounts.Profile actor, UUID course, UUID assessmentId, int version, MultipartFile pdf) {
        actor.require(Accounts.Role.STUDENT);
        Courses.Course workspace = courses.workspace(actor, course, true);
        Assessments.Assessment assessment = assessments.find(course, assessmentId);
        Attempt attempt = studentAttempt(actor, assessmentId, true).orElseThrow(ApiErrors::notFound);
        if (attempt.state() != State.DRAFT) {
            return view(assessment, attempt, false);
        }
        if (attempt.expired(now())) {
            finish(assessment, attempt, attempt.cutoffAt());
            return view(assessment, find(assessmentId, attempt.id(), false), false);
        }
        workspace.requireOpen();
        checkVersion(attempt, version);
        if (assessment.format() != Assessments.Format.PDF) {
            throw ApiErrors.invalid("This assessment uses in-app answers.");
        }
        UUID file = files.store(pdf, true);
        OffsetDateTime savedAt = now();
        if (attempt.expired(savedAt)) {
            files.delete(file);
            finish(assessment, attempt, attempt.cutoffAt());
        } else {
            touchDraft(attempt, savedAt, file);
            files.delete(attempt.pdfFileId());
        }
        return view(assessment, find(assessmentId, attempt.id(), false), false);
    }

    List<Summary> submissions(Accounts.Profile actor, UUID course, UUID assessmentId) {
        courses.owned(actor, course, false);
        assessments.find(course, assessmentId);
        return db.sql("""
                select a.id, p.name, a.state, a.ended_at, a.total_marks from attempts a
                join profiles p on p.id = a.student_id
                where a.assessment_id = :assessment and a.state <> 'DRAFT'
                order by a.ended_at desc
                """).param("assessment", assessmentId).query(Summary.class).list();
    }

    View review(Accounts.Profile actor, UUID course, UUID assessmentId, UUID attemptId) {
        courses.owned(actor, course, false);
        Assessments.Assessment assessment = assessments.find(course, assessmentId);
        Attempt attempt = find(assessmentId, attemptId, false);
        requireSubmitted(attempt);
        return view(assessment, attempt, true);
    }

    @Transactional
    View grade(Accounts.Profile actor, UUID course, UUID assessmentId, UUID attemptId, Grade input) {
        courses.owned(actor, course, false);
        Assessments.Assessment assessment = assessments.find(course, assessmentId);
        Attempt attempt = find(assessmentId, attemptId, true);
        requireSubmitted(attempt);
        if (attempt.state() == State.PUBLISHED) {
            return view(assessment, attempt, true);
        }
        if (attempt.state() == State.PENDING_GRADING) {
            throw ApiErrors.conflict("Automatic grading is still in progress.");
        }
        BigDecimal total;
        if (assessment.format() == Assessments.Format.PDF) {
            total = validMarks(input.pdfMarks(), assessment.maxMarks());
        } else {
            List<Assessments.Question> questions = assessments.questions(assessmentId);
            List<Assessments.Question> written = questions.stream()
                    .filter(question -> question.kind() == Assessments.QuestionKind.WRITTEN).toList();
            if (input.marks().size() != written.size()) {
                throw ApiErrors.invalid("Enter marks for every written question.");
            }
            for (Assessments.Question question : written) {
                scoreQuestion(attempt.id(), question.id(), validMarks(input.marks().get(question.id()), question.maxMarks()));
            }
            total = total(attempt.id());
        }
        db.sql("""
                update attempts set state = :state, total_marks = :total, feedback = :feedback,
                   published_at = :published where id = :id
                """).param("state", input.publish() ? State.PUBLISHED.name() : State.READY.name())
                .param("total", total).param("feedback", input.feedback().strip())
                .param("published", input.publish() ? now() : null).param("id", attemptId).update();
        return view(assessment, find(assessmentId, attemptId, false), true);
    }

    ResponseEntity<byte[]> download(Accounts.Profile actor, UUID course, UUID assessmentId, UUID attemptId) {
        Courses.Course workspace = courses.workspace(actor, course, false);
        assessments.find(course, assessmentId);
        Attempt attempt = find(assessmentId, attemptId, false);
        if (workspace.owns(actor)) {
            requireSubmitted(attempt);
        } else if (!attempt.studentId().equals(actor.id())) {
            throw ApiErrors.notFound();
        }
        return files.download(attempt.pdfFileId());
    }

    @Transactional
    boolean expireNext() {
        Optional<Attempt> expired = db.sql("""
                select * from attempts where state = 'DRAFT' and cutoff_at <= now()
                order by cutoff_at limit 1 for update skip locked
                """).query(Attempt.class).optional();
        expired.ifPresent(attempt -> finish(assessmentFor(attempt), attempt, attempt.cutoffAt()));
        return expired.isPresent();
    }

    @Transactional
    boolean gradeNext() {
        Optional<Attempt> pending = db.sql("""
                select * from attempts where state = 'PENDING_GRADING'
                order by ended_at limit 1 for update skip locked
                """).query(Attempt.class).optional();
        pending.ifPresent(attempt -> autoGrade(assessmentFor(attempt), attempt));
        return pending.isPresent();
    }

    private Assessments.Assessment assessmentFor(Attempt attempt) {
        UUID course = db.sql("select course_id from assessments where id = :id")
                .param("id", attempt.assessmentId()).query(UUID.class).single();
        return assessments.find(course, attempt.assessmentId());
    }

    private void touchDraft(Attempt attempt, OffsetDateTime savedAt, UUID file) {
        db.sql("update attempts set saved_at = :saved, version = version + 1, pdf_file_id = :file where id = :id")
                .param("saved", savedAt).param("file", file).param("id", attempt.id()).update();
    }

    private void checkVersion(Attempt attempt, int expected) {
        if (attempt.version() != expected) {
            throw ApiErrors.conflict("This draft changed in another request. Reload it before saving again.");
        }
    }

    private void requireSubmitted(Attempt attempt) {
        if (attempt.state() == State.DRAFT) {
            throw ApiErrors.notFound();
        }
    }

    private void saveAnswers(Attempt attempt, List<Assessments.Question> questions, Map<UUID, List<String>> responses) {
        if (responses.size() > questions.size()
                || !questions.stream().map(Assessments.Question::id).toList().containsAll(responses.keySet())) {
            throw ApiErrors.invalid("An answer does not belong to this assessment.");
        }
        for (Assessments.Question question : questions) {
            List<String> response = responses.getOrDefault(question.id(), List.of());
            boolean valid = switch (question.kind()) {
                case WRITTEN -> response.size() <= 1;
                case TRUE_FALSE -> response.size() <= 1 && question.choices().containsAll(response);
                case CHOICE -> question.choices().containsAll(response);
            };
            if (!valid || new HashSet<>(response).size() != response.size()) {
                throw ApiErrors.invalid("Check the answer to question " + question.position() + ".");
            }
            db.sql("""
                    insert into answers (attempt_id, question_id, response) values (:attempt, :question, :response)
                    on conflict (attempt_id, question_id) do update set response = excluded.response
                    """).param("attempt", attempt.id()).param("question", question.id())
                    .param("response", Assessments.array(response)).update();
        }
    }

    private void finish(Assessments.Assessment assessment, Attempt attempt, OffsetDateTime endedAt) {
        State state = assessment.releaseMode() == Assessments.Release.BACKGROUND
                && assessment.format() == Assessments.Format.QUESTIONS
                ? State.PENDING_GRADING : State.AWAITING_REVIEW;
        db.sql("update attempts set state = :state, ended_at = :ended where id = :id")
                .param("state", state.name()).param("ended", endedAt).param("id", attempt.id()).update();
        if (state != State.PENDING_GRADING && assessment.format() == Assessments.Format.QUESTIONS) {
            autoGrade(assessment, attempt);
        }
    }

    private void autoGrade(Assessments.Assessment assessment, Attempt attempt) {
        boolean manual = false;
        Map<UUID, List<String>> responses = new HashMap<>();
        for (Answer answer : answers(attempt.id(), false)) {
            responses.put(answer.questionId(), answer.response());
        }
        for (Assessments.Question question : assessments.questions(assessment.id())) {
            if (question.kind() == Assessments.QuestionKind.WRITTEN) {
                manual = true;
            } else {
                var selected = new HashSet<>(responses.getOrDefault(question.id(), List.of()));
                BigDecimal marks = selected.equals(new HashSet<>(question.correct())) ? question.maxMarks() : BigDecimal.ZERO;
                scoreQuestion(attempt.id(), question.id(), marks);
            }
        }
        State state = manual ? State.AWAITING_REVIEW
                : assessment.releaseMode() == Assessments.Release.HOLD ? State.READY : State.PUBLISHED;
        db.sql("""
                update attempts set state = :state, total_marks = :total, published_at = :published where id = :id
                """).param("state", state.name()).param("total", manual ? null : total(attempt.id()))
                .param("published", state == State.PUBLISHED ? now() : null).param("id", attempt.id()).update();
    }

    private void scoreQuestion(UUID attempt, UUID question, BigDecimal marks) {
        db.sql("""
                insert into answers (attempt_id, question_id, response, marks)
                values (:attempt, :question, array[]::text[], :marks)
                on conflict (attempt_id, question_id) do update set marks = excluded.marks
                """).param("attempt", attempt).param("question", question).param("marks", marks).update();
    }

    private BigDecimal total(UUID id) {
        return db.sql("select coalesce(sum(marks), 0) from answers where attempt_id = :id")
                .param("id", id).query(BigDecimal.class).single();
    }

    private BigDecimal validMarks(BigDecimal marks, BigDecimal maximum) {
        if (marks == null || marks.signum() < 0 || marks.compareTo(maximum) > 0) {
            throw ApiErrors.invalid("Marks must be between zero and the maximum.");
        }
        return marks;
    }

    private Optional<Attempt> studentAttempt(Accounts.Profile actor, UUID assessment, boolean lock) {
        return db.sql("select * from attempts where assessment_id = :assessment and student_id = :student"
                + (lock ? " for update" : "")).param("assessment", assessment).param("student", actor.id())
                .query(Attempt.class).optional();
    }

    private Attempt find(UUID assessment, UUID attempt, boolean lock) {
        return db.sql("select * from attempts where assessment_id = :assessment and id = :id"
                + (lock ? " for update" : "")).param("assessment", assessment).param("id", attempt)
                .query(Attempt.class).optional().orElseThrow(ApiErrors::notFound);
    }

    private List<Answer> answers(UUID id, boolean showMarks) {
        return db.sql("select question_id, response, marks from answers where attempt_id = :id").param("id", id)
                .query((row, index) -> new Answer(row.getObject("question_id", UUID.class),
                        Assessments.strings(row, "response"), showMarks ? row.getBigDecimal("marks") : null)).list();
    }

    private View view(Assessments.Assessment assessment, Attempt attempt, boolean instructor) {
        boolean showMarks = instructor || attempt.state() == State.PUBLISHED;
        List<Assessments.Question> questions = assessments.questions(assessment.id());
        if (!instructor) {
            questions = questions.stream().map(Assessments.Question::studentView).toList();
        }
        String pdfName = attempt.pdfFileId() == null ? null : db.sql("select name from files where id = :id")
                .param("id", attempt.pdfFileId()).query(String.class).single();
        UUID thread = db.sql("select id from threads where attempt_id = :id")
                .param("id", attempt.id()).query(UUID.class).single();
        return new View(attempt.id(), attempt.state(), attempt.version(), attempt.startedAt(), attempt.cutoffAt(),
                attempt.savedAt(), attempt.endedAt(), attempt.publishedAt(), now(), assessment.instructions(),
                pdfName, thread, questions, answers(attempt.id(), showMarks), showMarks ? attempt.totalMarks() : null,
                showMarks ? attempt.feedback() : "");
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }
}
