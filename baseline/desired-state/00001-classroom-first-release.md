# 00001 Classroom first release
date: 2026-12-07

Oduva Marga means “the road to study.” Its first minor release is a private, self-hosted, single-tenant learning management system for one institution. It covers the classroom from account creation and course approval through teaching, assessment, grading, and discussion. University administration, broader student management, and Spring AI features are future work.

## End state

```mermaid
flowchart LR
    IT["IT administrator"] -->|Creates accounts| ID["Self-hosted Keycloak"]
    P["Professor"] -->|Proposes course| CQ["Course approval queue"]
    IT -->|Approves or declines| CQ
    CQ -->|Approval lists the course| C["Signed-in catalog"]
    S["Student"] -->|Finds course| C
    S -->|Requests enrollment| EQ["Enrollment approval queue"]
    P -->|Approves or declines| EQ
    EQ -->|Approval grants access| W["Course workspace"]
    W -->|Professor selects Archive course| A["Read-only student archive"]
```

```mermaid
sequenceDiagram
    participant S as Student
    participant L as LMS
    participant P as Professor
    S->>L: Start an available assessment
    L-->>S: Return the attempt and any timed cutoff
    loop While the attempt is open
        S->>L: Sync draft periodically or select Save
        L-->>S: Confirm the last saved draft
    end
    alt Student selects Submit while the attempt is open
        S->>L: Submit final answers or PDF
    else Timed cutoff is reached
        L->>L: Finalize the latest saved draft
    end
    opt Attempt has objective questions
        L->>L: Score objective questions inline or in the background
    end
    opt Professor review or release required
        P->>L: Grade written answers or PDF and publish results
    end
    L-->>S: Show published scores and feedback
```

```mermaid
flowchart LR
    G["Class discussion"] -->|Visible to the class| T["Conversations tab"]
    L["Lecture discussion"] -->|Visible to the class| T
    A["Assignment discussion"] -->|Visible to the class| T
    S["Assignment, quiz, or exam submission thread"] -->|Visible to the student and course professor| T
    T -->|Filter by scope, visibility, and unread status| R["Threads the viewer can access"]
```

### Accounts and approvals

- [ ] Deployment creates a temporary Keycloak bootstrap administrator and the first named LMS IT administrator. The bootstrap account is removed after the named administrator verifies access. Deployment operators have a documented Keycloak recovery procedure from the host.
- [ ] Named IT administrators sign in with MFA and manage profiles for students, professors, and other IT administrators from the LMS portal. Profile creation, role assignment, and account activation are controlled by IT administrators.
- [ ] Professors submit courses with a title, semester, year, start date, and end date. An IT administrator approves or declines each request in the course queue, and the professor can see its status.
- [ ] Students search the signed-in catalog of approved courses by title, professor, or semester. They can request enrollment from the course summary while the course is unarchived. The course professor approves or declines requests in the enrollment queue, and students can see their status.
- [ ] Course membership and role govern access to all course pages, files, submissions, grades, and discussions, including when opened through a direct link. Student access to classroom content starts with enrollment approval.

### Course workspace and calendar

- [ ] Every course has About, Syllabus, Calendar, Assignments, Quizzes, Exams, and Conversations sections. Professors can publish lessons, files, links, and announcements. Enrolled students can read the published material.
- [ ] Professors can schedule individual class meetings and recurring class meetings, as well as assessment dates and availability windows. Calendar entries link directly to the corresponding lecture, material, or assessment.
- [ ] Course start and end dates are informational and appear in the course details. The professor selects **Archive course** to close enrollment and make the course read-only for students. Enrolled students keep access to published material, discussions they could access, and their own grades and feedback. Professors can finish grading and publish results after archiving.

### Assessments and grading

- [ ] Quizzes, assignments, and exams support in-app questions. Assignments and exams also support PDF submissions in response to questions provided as text or a file. Professors choose the response format when creating the assessment.
- [ ] In-app questions have individual maximum marks. The published result shows earned and maximum marks per question and the summed total. A PDF submission shows the earned and maximum total for the submission.
- [ ] Choice and true/false questions are auto-graded. Professors grade written answers and PDFs, including the written questions in mixed assessments. The professor can configure fully auto-graded results to publish immediately, publish after background grading, or be held for release. Results requiring manual grading are published after professor review.
- [ ] Any assessment can be timed or untimed. A timed attempt displays a countdown from the moment the student starts. The server records the start, computes the cutoff from the earlier of the duration expiring or the assessment closing, and retains the original timestamps across reloads and reconnects. The student can see the applicable time limit before starting.
- [ ] An in-progress attempt syncs drafts periodically. **Save** requests a sync on demand and shows when the server last saved the draft. **Submit** finalizes the attempt. A timed attempt that reaches cutoff is finalized once using the answers and completed PDF uploads saved by then, even if the browser is closed. The server records when the attempt ended and enforces the cutoff for both saves and submissions.
- [ ] Saved drafts, final submissions, and pending background grades survive a service restart. Retries preserve one final submission for each attempt and one result per grading run.

### Conversations and interface

- [ ] Professors and enrolled students share a general course discussion, plus discussions for individual lectures and assignments. Each student's assignment, quiz, and exam submissions have a private conversation with the course professor for questions, grading, and feedback.
- [ ] The Conversations tab lists all threads the viewer can access in one shadcn/ui table or responsive list. Each thread identifies its context, and filters cover discussion scope, visibility, and unread status. The same access rules apply in the aggregate view and on the source page.
- [ ] The LMS uses React with TypeScript and Vite for the frontend, with stock shadcn/ui components, default styling, and stock charts where charts are needed. Spring Boot handles the backend. [shadcn/ui Vite setup](https://ui.shadcn.com/docs/installation/vite) · [Spring AI](https://spring.io/projects/spring-ai)
- [ ] The LMS supports two themes, light and dark, and remembers the user's selection. Catalog, approval queues, calendars, conversations, and assessments remain usable on phones, tablets, laptops, and desktops, including filters, countdowns, and save and submit controls. [shadcn/ui theming](https://ui.shadcn.com/docs/theming)

### Deployment and release

- [ ] One repository contains the app, container definitions, Podman Compose configuration, Keycloak realm setup, and operator documentation. The reference deployment runs on one host and includes the frontend, backend, identity provider, database, and persistent file storage under the institution's control. Classroom use requires no external hosted service. [Podman Compose documentation](https://docs.podman.io/en/latest/markdown/podman-compose.1.html)
- [ ] Keycloak runs in production mode on a persistent, supported database. Users sign in through OpenID Connect over HTTPS. Keycloak administration and management access is limited to authorized operators and services. The LMS provisions accounts with only the privileges it needs in its application realm. [Keycloak production guidance](https://www.keycloak.org/server/configuration-production) · [Spring Security OpenID Connect login](https://docs.spring.io/spring-security/reference/servlet/oauth2/login/index.html)
- [ ] Spring Security enforces roles and course membership on the server, including for files, grades, and discussions. Operators can check Spring Boot health and readiness. Access to sensitive management endpoints and diagnostic details is restricted. [Spring Security authorization](https://docs.spring.io/spring-security/reference/servlet/authorization/index.html) · [Spring Boot Actuator](https://docs.spring.io/spring-boot/reference/actuator/endpoints.html)
- [ ] The deployed React app serves an optimized production build. Components and hooks follow React's documented rules, with type checking and linting as part of verification. [Rules of React](https://react.dev/reference/rules) · [Vite production builds](https://vite.dev/guide/build.html)
- [ ] The setup documents configuration, HTTPS, administrator bootstrap and recovery, upgrades, and backup and restore of application, identity, and uploaded-file data. Operators supply deployment secrets outside version control. Account and classroom data persist across service restarts.
- [ ] The code is structured around readable classroom workflows. Verification includes build and deployment checks and manual walkthroughs with all three roles. The engineer's testing constraint is **no unit or integration tests**.
- [ ] All first-release features and the self-hosted deployment are delivered together. Compatibility-breaking changes are allowed during development before the first release tag. Creating that tag requires the engineer's explicit go-ahead.

## Arrival decisions

### D1. Deliver the complete classroom in the first minor release

The first release combines course setup, teaching materials, assessments, grading, and conversations with the self-hosted installer. Students and professors can use it for an entire course. A setup-only or materials-only release would leave coursework and feedback outside the classroom.

### D2. Make approved courses discoverable from the signed-in catalog

Students can discover relevant courses independently, while the professor decides who joins. Link- or code-only discovery would require professors to distribute access details for each offering.

### D3. Remove the temporary Keycloak administrator after setup

Named administrators handle daily operations with MFA. A permanent emergency account would add a privileged credential to maintain throughout the installation's life. [Keycloak bootstrap and recovery guide](https://www.keycloak.org/server/bootstrap-admin-recovery)

### D4. Auto-grade objective questions and have professors grade written work

Choice and true/false questions support immediate feedback. Professors can award partial credit for written answers. Exact-match grading for short text would require professors to enumerate acceptable variations.

### D5. Submit saved work at the timed cutoff

Periodic sync and an explicit Save give students two ways to persist drafts. Submit is a separate action. Expiring attempts and asking professors to review them would add manual handling for routine timeouts and disconnects.

### D6. Let professors archive courses manually

The professor decides when course participation ends, and enrolled students can revisit materials and feedback afterward. Date-driven archiving would tie student access to informational semester dates. A staff-only archive would also remove access to published materials and feedback.

### D7. Record a responsive stock shadcn/ui design system at the guidelines level

The stock component library, light and dark themes, and responsive layouts carry the design. Maintaining course-screen renders would repeat the stock component reference. [shadcn/ui documentation](https://ui.shadcn.com/docs)

## Settles

- Add the LMS design system at `level: guidelines`, using stock shadcn/ui components and charts, default light and dark themes, and responsive layouts across phone, tablet, laptop, and desktop sizes.
