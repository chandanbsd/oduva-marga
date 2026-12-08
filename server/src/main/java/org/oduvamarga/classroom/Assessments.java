package org.oduvamarga.classroom;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
class Assessments {
    enum Kind { ASSIGNMENT, QUIZ, EXAM }
    enum Format { QUESTIONS, PDF }
    enum Release { IMMEDIATE, BACKGROUND, HOLD }
    enum QuestionKind { CHOICE, TRUE_FALSE, WRITTEN }

    record Assessment(UUID id, UUID courseId, Kind kind, Format format, String title, String instructions,
                      UUID promptFileId, BigDecimal maxMarks, OffsetDateTime opensAt, OffsetDateTime closesAt,
                      Integer durationMinutes, Release releaseMode, OffsetDateTime publishedAt, UUID threadId) {
        Assessment preview() {
            return new Assessment(id, courseId, kind, format, title, "", promptFileId, maxMarks, opensAt, closesAt,
                    durationMinutes, releaseMode, publishedAt, threadId);
        }
    }

    record Question(UUID id, int position, QuestionKind kind, String text, BigDecimal maxMarks,
                    List<String> choices, List<String> correct) {
        Question studentView() {
            return new Question(id, position, kind, text, maxMarks, choices, List.of());
        }
    }

    record QuestionInput(@NotNull QuestionKind kind, @NotBlank @Size(max = 4000) String text,
                         @NotNull @DecimalMin("0.01") @DecimalMax("999999") @Digits(integer = 6, fraction = 2)
                         BigDecimal maxMarks,
                         @NotNull @Size(max = 20) List<@NotBlank @Size(max = 300) String> choices,
                         @NotNull @Size(max = 20) List<@NotBlank @Size(max = 300) String> correct) {
    }

    record Publish(@NotNull Kind kind, @NotNull Format format, @NotBlank @Size(max = 200) String title,
                   @NotNull @Size(max = 32000) String instructions,
                   OffsetDateTime opensAt, OffsetDateTime closesAt, @Min(1) @Max(10080) Integer durationMinutes,
                   @NotNull Release releaseMode,
                   @DecimalMin("0.01") @DecimalMax("999999") @Digits(integer = 6, fraction = 2) BigDecimal maxMarks,
                   @NotNull @Size(max = 100) List<@NotNull @Valid QuestionInput> questions) {
    }

    private static final String ASSESSMENT = """
            select a.*, t.id as thread_id from assessments a left join threads t on t.assessment_id = a.id
            where a.course_id = :course
            """;

    private final JdbcClient db;
    private final Courses courses;
    private final CourseFiles files;

    Assessments(JdbcClient db, Courses courses, CourseFiles files) {
        this.db = db;
        this.courses = courses;
        this.files = files;
    }

    List<Assessment> list(Accounts.Profile actor, UUID course) {
        Courses.Course workspace = courses.workspace(actor, course, false);
        List<Assessment> list = db.sql(ASSESSMENT + " order by a.published_at desc")
                .param("course", course).query(Assessment.class).list();
        return workspace.owns(actor) ? list : list.stream().map(Assessment::preview).toList();
    }

    Assessment detail(Accounts.Profile actor, UUID course, UUID id) {
        Courses.Course workspace = courses.workspace(actor, course, false);
        Assessment assessment = find(course, id);
        return workspace.owns(actor) ? assessment : assessment.preview();
    }

    List<Question> previewQuestions(Accounts.Profile actor, UUID course, UUID id) {
        courses.owned(actor, course, false);
        find(course, id);
        return questions(id);
    }

    Assessment find(UUID course, UUID id) {
        return db.sql(ASSESSMENT + " and a.id = :id").param("course", course).param("id", id)
                .query(Assessment.class).optional().orElseThrow(ApiErrors::notFound);
    }

    @Transactional
    UUID publish(Accounts.Profile actor, UUID course, Publish input, MultipartFile prompt) {
        courses.owned(actor, course, true).requireOpen();
        if (input.opensAt() != null && input.closesAt() != null && !input.closesAt().isAfter(input.opensAt())) {
            throw ApiErrors.invalid("The assessment must close after it opens.");
        }
        BigDecimal maxMarks = maximum(input, prompt);
        UUID file = prompt == null ? null : files.store(prompt, false);
        UUID id = db.sql("""
                insert into assessments
                    (course_id, kind, format, title, instructions, prompt_file_id, max_marks,
                     opens_at, closes_at, duration_minutes, release_mode)
                values (:course, :kind, :format, :title, :instructions, :file, :max,
                        :opens, :closes, :duration, :release) returning id
                """).param("course", course).param("kind", input.kind().name()).param("format", input.format().name())
                .param("title", input.title().strip()).param("instructions", input.instructions().strip())
                .param("file", file).param("max", maxMarks).param("opens", input.opensAt())
                .param("closes", input.closesAt()).param("duration", input.durationMinutes())
                .param("release", input.releaseMode().name()).query(UUID.class).single();
        for (int position = 0; position < input.questions().size(); position++) {
            addQuestion(id, position + 1, input.questions().get(position));
        }
        if (input.kind() == Kind.ASSIGNMENT) {
            db.sql("insert into threads (course_id, scope, assessment_id) values (:course, 'ASSIGNMENT', :id)")
                    .param("course", course).param("id", id).update();
        }
        return id;
    }

    List<Question> questions(UUID assessment) {
        return db.sql("select * from questions where assessment_id = :id order by position")
                .param("id", assessment).query((row, index) -> new Question(
                        row.getObject("id", UUID.class), row.getInt("position"),
                        QuestionKind.valueOf(row.getString("kind")), row.getString("text"),
                        row.getBigDecimal("max_marks"), strings(row, "choices"), strings(row, "correct"))).list();
    }

    ResponseEntity<byte[]> prompt(Accounts.Profile actor, UUID course, UUID id) {
        Courses.Course workspace = courses.workspace(actor, course, false);
        Assessment assessment = find(course, id);
        if (!workspace.owns(actor) && !db.sql("""
                select exists(select 1 from attempts where assessment_id = :id and student_id = :student)
                """).param("id", id).param("student", actor.id()).query(Boolean.class).single()) {
            throw ApiErrors.forbidden();
        }
        return files.download(assessment.promptFileId());
    }

    static List<String> strings(ResultSet row, String column) throws SQLException {
        return List.of((String[]) row.getArray(column).getArray());
    }

    static SqlArrayValue array(List<String> values) {
        return new SqlArrayValue("text", values.toArray());
    }

    private BigDecimal maximum(Publish input, MultipartFile prompt) {
        if (input.format() == Format.PDF) {
            if (input.kind() == Kind.QUIZ || !input.questions().isEmpty() || input.maxMarks() == null) {
                throw ApiErrors.invalid("PDF assignments and exams require an overall maximum and a PDF response.");
            }
            if (input.instructions().isBlank() && prompt == null) {
                throw ApiErrors.invalid("Add instructions or attach the questions for the PDF response.");
            }
            return input.maxMarks();
        }
        if (input.questions().isEmpty()) {
            throw ApiErrors.invalid("Add at least one question.");
        }
        return input.questions().stream().map(QuestionInput::maxMarks).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private void addQuestion(UUID id, int position, QuestionInput input) {
        List<String> choices = switch (input.kind()) {
            case CHOICE -> input.choices().stream().map(String::strip).toList();
            case TRUE_FALSE -> List.of("True", "False");
            case WRITTEN -> List.of();
        };
        List<String> correct = input.correct().stream().map(String::strip).toList();
        boolean valid = switch (input.kind()) {
            case WRITTEN -> correct.isEmpty();
            case TRUE_FALSE -> correct.size() == 1 && choices.containsAll(correct);
            case CHOICE -> choices.size() >= 2 && new HashSet<>(choices).size() == choices.size()
                    && !correct.isEmpty() && new HashSet<>(correct).size() == correct.size()
                    && choices.containsAll(correct);
        };
        if (!valid) {
            throw ApiErrors.invalid("Check the choices and correct answers for question " + position + ".");
        }
        db.sql("""
                insert into questions (assessment_id, position, kind, text, max_marks, choices, correct)
                values (:id, :position, :kind, :text, :marks, :choices, :correct)
                """).param("id", id).param("position", position).param("kind", input.kind().name())
                .param("text", input.text().strip()).param("marks", input.maxMarks())
                .param("choices", array(choices)).param("correct", array(correct)).update();
    }
}
