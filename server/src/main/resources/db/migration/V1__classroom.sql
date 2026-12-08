create table profiles (
    id uuid primary key,
    email text not null unique,
    name text not null,
    role text not null check (role in ('ADMIN', 'PROFESSOR', 'STUDENT')),
    enabled boolean not null default true,
    valid_after timestamptz,
    first_login_at timestamptz
);

create table courses (
    id uuid primary key default gen_random_uuid(),
    professor_id uuid not null references profiles(id),
    title text not null,
    semester text not null,
    year integer not null,
    start_date date not null,
    end_date date not null check (end_date >= start_date),
    about text not null default '',
    syllabus text not null default '',
    approval text not null default 'PENDING' check (approval in ('PENDING', 'APPROVED', 'DECLINED')),
    decided_by uuid references profiles(id),
    decided_at timestamptz,
    archived_at timestamptz,
    created_at timestamptz not null default now()
);

create table enrollments (
    course_id uuid not null references courses(id),
    student_id uuid not null references profiles(id),
    status text not null default 'PENDING' check (status in ('PENDING', 'APPROVED', 'DECLINED')),
    requested_at timestamptz not null default now(),
    decided_at timestamptz,
    primary key (course_id, student_id)
);
create index enrollment_student_idx on enrollments(student_id, course_id);

create table files (
    id uuid primary key default gen_random_uuid(),
    name text not null,
    content bytea not null check (octet_length(content) <= 16777216)
);

create table meetings (
    id uuid primary key default gen_random_uuid(),
    course_id uuid not null references courses(id),
    title text not null,
    description text not null default '',
    starts_at timestamptz not null,
    ends_at timestamptz not null check (ends_at > starts_at)
);
create index meeting_calendar_idx on meetings(course_id, starts_at);

create table materials (
    id uuid primary key default gen_random_uuid(),
    course_id uuid not null references courses(id),
    kind text not null check (kind in ('LESSON', 'FILE', 'LINK', 'ANNOUNCEMENT')),
    title text not null,
    body text not null default '',
    url text,
    file_id uuid references files(id),
    calendar_at timestamptz,
    published_at timestamptz not null default now()
);
create index material_course_idx on materials(course_id, published_at);

create table assessments (
    id uuid primary key default gen_random_uuid(),
    course_id uuid not null references courses(id),
    kind text not null check (kind in ('ASSIGNMENT', 'QUIZ', 'EXAM')),
    format text not null check (format in ('QUESTIONS', 'PDF')),
    title text not null,
    instructions text not null default '',
    prompt_file_id uuid references files(id),
    max_marks numeric(10, 2) not null check (max_marks > 0),
    opens_at timestamptz,
    closes_at timestamptz,
    duration_minutes integer check (duration_minutes > 0),
    release_mode text not null check (release_mode in ('IMMEDIATE', 'BACKGROUND', 'HOLD')),
    published_at timestamptz not null default now(),
    check (closes_at is null or opens_at is null or closes_at > opens_at),
    check (kind <> 'QUIZ' or format = 'QUESTIONS')
);
create index assessment_course_idx on assessments(course_id, published_at);

create table questions (
    id uuid primary key default gen_random_uuid(),
    assessment_id uuid not null references assessments(id),
    position integer not null,
    kind text not null check (kind in ('CHOICE', 'TRUE_FALSE', 'WRITTEN')),
    text text not null,
    max_marks numeric(10, 2) not null check (max_marks > 0),
    choices text[] not null,
    correct text[] not null,
    unique (assessment_id, position)
);

create table attempts (
    id uuid primary key default gen_random_uuid(),
    assessment_id uuid not null references assessments(id),
    student_id uuid not null references profiles(id),
    state text not null check (state in ('DRAFT', 'PENDING_GRADING', 'AWAITING_REVIEW', 'READY', 'PUBLISHED')),
    version integer not null default 0,
    started_at timestamptz not null,
    cutoff_at timestamptz,
    saved_at timestamptz,
    ended_at timestamptz,
    published_at timestamptz,
    pdf_file_id uuid references files(id),
    total_marks numeric(10, 2),
    feedback text not null default '',
    unique (assessment_id, student_id)
);
create index attempt_cutoff_idx on attempts(cutoff_at) where state = 'DRAFT';
create index attempt_grading_idx on attempts(ended_at) where state = 'PENDING_GRADING';

create table answers (
    attempt_id uuid not null references attempts(id),
    question_id uuid not null references questions(id),
    response text[] not null,
    marks numeric(10, 2),
    primary key (attempt_id, question_id)
);

create table threads (
    id uuid primary key default gen_random_uuid(),
    course_id uuid not null references courses(id),
    scope text not null check (scope in ('COURSE', 'LECTURE', 'ASSIGNMENT', 'SUBMISSION')),
    meeting_id uuid references meetings(id),
    assessment_id uuid references assessments(id),
    attempt_id uuid references attempts(id),
    check (
        (scope = 'COURSE' and meeting_id is null and assessment_id is null and attempt_id is null)
        or (scope = 'LECTURE' and meeting_id is not null and assessment_id is null and attempt_id is null)
        or (scope = 'ASSIGNMENT' and meeting_id is null and assessment_id is not null and attempt_id is null)
        or (scope = 'SUBMISSION' and meeting_id is null and assessment_id is null and attempt_id is not null)
    )
);
create index thread_course_idx on threads(course_id);
create unique index thread_course_general_idx on threads(course_id) where scope = 'COURSE';
create unique index thread_meeting_idx on threads(meeting_id) where meeting_id is not null;
create unique index thread_assessment_idx on threads(assessment_id) where assessment_id is not null;
create unique index thread_attempt_idx on threads(attempt_id) where attempt_id is not null;

create table messages (
    id bigint generated always as identity primary key,
    thread_id uuid not null references threads(id),
    author_id uuid not null references profiles(id),
    body text not null,
    sent_at timestamptz not null default now()
);
create index message_thread_recent_idx on messages(thread_id, id desc);

create table thread_reads (
    thread_id uuid not null references threads(id),
    profile_id uuid not null references profiles(id),
    last_message_id bigint not null,
    primary key (thread_id, profile_id)
);
