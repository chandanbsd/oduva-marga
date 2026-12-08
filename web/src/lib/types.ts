export type Role = "ADMIN" | "PROFESSOR" | "STUDENT"
export type Profile = { id: string; email: string; name: string; role: Role; enabled: boolean }
export type Session = { profile: Profile; csrfToken: string; csrfHeader: string }
export type Status = "PENDING" | "APPROVED" | "DECLINED"

export type CourseSummary = {
  id: string
  title: string
  professorName: string
  semester: string
  year: number
  startDate: string
  endDate: string
  approval: Status
  archivedAt: string | null
  enrollmentStatus: Status | null
  summary: string
}
export type Course = Omit<CourseSummary, "summary" | "enrollmentStatus"> & {
  professorId: string
  about: string
  syllabus: string
}
export type Enrollment = { studentId: string; name: string; email: string; status: Status; requestedAt: string }
export type Created = { id: string }

export type MaterialKind = "LESSON" | "FILE" | "LINK" | "ANNOUNCEMENT"
export type Material = {
  id: string
  kind: MaterialKind
  title: string
  body: string
  url: string | null
  fileId: string | null
  calendarAt: string | null
  publishedAt: string
}
export type Meeting = {
  id: string
  title: string
  description: string
  startsAt: string
  endsAt: string
  threadId: string
}

export type AssessmentKind = "ASSIGNMENT" | "QUIZ" | "EXAM"
export type Assessment = {
  id: string
  courseId: string
  kind: AssessmentKind
  format: "QUESTIONS" | "PDF"
  title: string
  instructions: string
  promptFileId: string | null
  maxMarks: number
  opensAt: string | null
  closesAt: string | null
  durationMinutes: number | null
  releaseMode: "IMMEDIATE" | "BACKGROUND" | "HOLD"
  threadId: string | null
}
export type QuestionKind = "CHOICE" | "TRUE_FALSE" | "WRITTEN"
export type Question = {
  id: string
  position: number
  kind: QuestionKind
  text: string
  maxMarks: number
  choices: string[]
  correct: string[]
}
export type AttemptState = "DRAFT" | "PENDING_GRADING" | "AWAITING_REVIEW" | "READY" | "PUBLISHED"
export type Answer = { questionId: string; response: string[]; marks: number | null }
export type Attempt = {
  id: string
  state: AttemptState
  version: number
  startedAt: string
  cutoffAt: string | null
  savedAt: string | null
  endedAt: string | null
  publishedAt: string | null
  serverTime: string
  instructions: string
  pdfName: string | null
  threadId: string
  questions: Question[]
  answers: Answer[]
  totalMarks: number | null
  feedback: string
}
export type Submission = { id: string; name: string; state: AttemptState; endedAt: string; totalMarks: number | null }

export type Scope = "COURSE" | "LECTURE" | "ASSIGNMENT" | "SUBMISSION"
export type Thread = { id: string; scope: Scope; title: string; lastActivity: string | null; unread: boolean }
export type Message = { id: number; authorId: string; author: string; body: string; sentAt: string }
export type Discussion = { thread: Thread; messages: Message[]; hasEarlier: boolean }
