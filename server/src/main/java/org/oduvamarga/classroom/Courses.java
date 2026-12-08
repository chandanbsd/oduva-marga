package org.oduvamarga.classroom;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class Courses {
    enum Status { PENDING, APPROVED, DECLINED }
    enum Decision { APPROVED, DECLINED }

    record Course(UUID id, UUID professorId, String professorName, String title, String semester, int year,
                  LocalDate startDate, LocalDate endDate, String about, String syllabus, Status approval,
                  OffsetDateTime archivedAt) {
        boolean owns(Accounts.Profile actor) {
            return actor.role() == Accounts.Role.PROFESSOR && professorId.equals(actor.id());
        }

        void requireOpen() {
            if (approval != Status.APPROVED || archivedAt != null) {
                throw ApiErrors.conflict("This course is not open for participation.");
            }
        }
    }

    record Summary(UUID id, String professorName, String title, String semester, int year,
                   LocalDate startDate, LocalDate endDate, String summary, Status approval,
                   OffsetDateTime archivedAt, Status enrollmentStatus) {
    }

    record Enrollment(UUID studentId, String name, String email, Status status, OffsetDateTime requestedAt) {
    }

    record Proposal(@NotBlank @Size(max = 200) String title, @NotBlank @Size(max = 40) String semester,
                    @Min(1900) @Max(9999) int year, @NotNull LocalDate startDate, @NotNull LocalDate endDate) {
    }

    record Details(@Size(max = 16000) String about, @Size(max = 32000) String syllabus) {
    }

    record Review(@NotNull Decision decision) {
    }

    private static final String COURSE = """
            select c.*, p.name as professor_name from courses c join profiles p on p.id = c.professor_id
            where c.id = :course
            """;

    private static final String SUMMARIES = """
            select c.id, p.name as professor_name, c.title, c.semester, c.year, c.start_date, c.end_date,
                   left(c.about, 500) as summary, c.approval, c.archived_at, e.status as enrollment_status
            from courses c join profiles p on p.id = c.professor_id
            left join enrollments e on e.course_id = c.id and e.student_id = :viewer
            """;

    private final JdbcClient db;

    Courses(JdbcClient db) {
        this.db = db;
    }

    List<Summary> catalog(Accounts.Profile actor) {
        actor.require(Accounts.Role.STUDENT);
        return summaries("where c.approval = 'APPROVED' order by c.year desc, c.title, c.id", actor);
    }

    List<Summary> mine(Accounts.Profile actor) {
        return switch (actor.role()) {
            case PROFESSOR -> summaries("where c.professor_id = :viewer order by c.created_at desc", actor);
            case STUDENT -> summaries("where e.status is not null order by e.requested_at desc", actor);
            case ADMIN -> throw ApiErrors.forbidden();
        };
    }

    List<Summary> approvalQueue(Accounts.Profile actor) {
        actor.require(Accounts.Role.ADMIN);
        return summaries("order by (c.approval = 'PENDING') desc, c.created_at desc", actor);
    }

    private List<Summary> summaries(String conditions, Accounts.Profile actor) {
        return db.sql(SUMMARIES + conditions).param("viewer", actor.id()).query(Summary.class).list();
    }

    @Transactional
    UUID propose(Accounts.Profile actor, Proposal proposal) {
        actor.require(Accounts.Role.PROFESSOR);
        if (proposal.endDate().isBefore(proposal.startDate())) {
            throw ApiErrors.invalid("The course end date must be on or after the start date.");
        }
        UUID id = db.sql("""
                insert into courses (professor_id, title, semester, year, start_date, end_date)
                values (:professor, :title, :semester, :year, :startDate, :endDate) returning id
                """)
                .param("professor", actor.id()).param("title", proposal.title().strip())
                .param("semester", proposal.semester().strip()).param("year", proposal.year())
                .param("startDate", proposal.startDate()).param("endDate", proposal.endDate())
                .query(UUID.class).single();
        db.sql("insert into threads (course_id, scope) values (:course, 'COURSE')").param("course", id).update();
        return id;
    }

    void decide(Accounts.Profile actor, UUID id, Decision decision) {
        actor.require(Accounts.Role.ADMIN);
        int count = db.sql("""
                update courses set approval = :decision, decided_by = :actor, decided_at = now()
                where id = :course and approval = 'PENDING'
                """).param("course", id).param("actor", actor.id()).param("decision", decision.name()).update();
        if (count == 0) {
            throw ApiErrors.conflict("This course request has already been decided or no longer exists.");
        }
    }

    @Transactional
    void requestEnrollment(Accounts.Profile actor, UUID id) {
        actor.require(Accounts.Role.STUDENT);
        find(id, true).requireOpen();
        db.sql("""
                insert into enrollments (course_id, student_id) values (:course, :student)
                on conflict (course_id, student_id) do nothing
                """).param("course", id).param("student", actor.id()).update();
    }

    List<Enrollment> enrollments(Accounts.Profile actor, UUID courseId) {
        owned(actor, courseId, false);
        return db.sql("""
                select e.student_id, p.name, p.email, e.status, e.requested_at
                from enrollments e join profiles p on p.id = e.student_id
                where e.course_id = :course
                order by (e.status = 'PENDING') desc, e.requested_at desc
                """).param("course", courseId).query(Enrollment.class).list();
    }

    @Transactional
    void decideEnrollment(Accounts.Profile actor, UUID courseId, UUID studentId, Decision decision) {
        owned(actor, courseId, true).requireOpen();
        int count = db.sql("""
                update enrollments set status = :decision, decided_at = now()
                where course_id = :course and student_id = :student and status = 'PENDING'
                """).param("course", courseId).param("student", studentId)
                .param("decision", decision.name()).update();
        if (count == 0) {
            throw ApiErrors.conflict("This enrollment request has already been decided or no longer exists.");
        }
    }

    void editDetails(Accounts.Profile actor, UUID id, Details details) {
        actor.require(Accounts.Role.PROFESSOR);
        if (details.about() == null && details.syllabus() == null) {
            throw ApiErrors.invalid("Provide course details or a syllabus.");
        }
        int updated = db.sql("""
                update courses set about = coalesce(:about, about), syllabus = coalesce(:syllabus, syllabus)
                where id = :course and professor_id = :actor and approval = 'APPROVED' and archived_at is null
                """).param("course", id).param("actor", actor.id())
                .param("about", details.about() == null ? null : details.about().strip())
                .param("syllabus", details.syllabus() == null ? null : details.syllabus().strip()).update();
        if (updated == 0) {
            throw ApiErrors.conflict("Course details can be edited by the professor while the course is open.");
        }
    }

    void archive(Accounts.Profile actor, UUID id) {
        actor.require(Accounts.Role.PROFESSOR);
        int updated = db.sql("""
                update courses set archived_at = coalesce(archived_at, now())
                where id = :course and professor_id = :actor and approval = 'APPROVED'
                """).param("course", id).param("actor", actor.id()).update();
        if (updated == 0) {
            throw ApiErrors.forbidden();
        }
    }

    Course workspace(Accounts.Profile actor, UUID id, boolean lock) {
        Course course = find(id, lock);
        if (course.owns(actor)) {
            return course;
        }
        if (actor.role() == Accounts.Role.STUDENT && course.approval() == Status.APPROVED
                && db.sql("""
                select exists(select 1 from enrollments where course_id = :course
                              and student_id = :actor and status = 'APPROVED')
                """).param("course", id).param("actor", actor.id()).query(Boolean.class).single()) {
            return course;
        }
        throw ApiErrors.forbidden();
    }

    Course owned(Accounts.Profile actor, UUID id, boolean lock) {
        actor.require(Accounts.Role.PROFESSOR);
        Course course = find(id, lock);
        if (!course.owns(actor)) {
            throw ApiErrors.forbidden();
        }
        return course;
    }

    private Course find(UUID id, boolean lock) {
        String statement = lock ? COURSE + " for share of c" : COURSE;
        return db.sql(statement).param("course", id).query(Course.class).optional().orElseThrow(ApiErrors::notFound);
    }
}
