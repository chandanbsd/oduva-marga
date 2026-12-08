import { useState } from "react"
import type { FormEvent } from "react"
import { useParams, useSearchParams } from "react-router-dom"
import { Badge } from "@/components/ui/badge"
import { Button, buttonVariants } from "@/components/ui/button"
import { Calendar } from "@/components/ui/calendar"
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog"
import { Input } from "@/components/ui/input"
import { NativeSelect, NativeSelectOption } from "@/components/ui/native-select"
import { Textarea } from "@/components/ui/textarea"
import { day, Empty, Feedback, Field, Panel, RouteButton, stamp, StatusBadge, Text } from "@/components/shared"
import { dateValue, multipart, send, useAction, useResource } from "@/lib/api"
import type { Assessment, AssessmentKind, Course, Enrollment, Material, Meeting, Session } from "@/lib/types"
import { AssessmentAuthor } from "./assessment-author"
import { ConversationsPage } from "./conversations"

const sections = [
  ["about", "About"], ["syllabus", "Syllabus"], ["calendar", "Calendar"],
  ["assignments", "Assignments"], ["quizzes", "Quizzes"], ["exams", "Exams"], ["conversations", "Conversations"],
] as const

type CourseProps = { course: Course; session: Session }

function canEdit({ course, session }: CourseProps) {
  return session.profile.role === "PROFESSOR" && course.approval === "APPROVED" && !course.archivedAt
}

export function CoursePage({ session }: { session: Session }) {
  const { courseId, section = "about" } = useParams()
  const course = useResource<Course>("/courses/" + courseId, !!courseId)
  if (!course.data) return <Feedback error={course.error} loading={course.isPending} />
  return <CourseWorkspace key={course.data.id} course={course.data} session={session} section={section} />
}

function CourseWorkspace({ course, session, section }: CourseProps & { section: string }) {
  const base = "/courses/" + course.id
  const professor = session.profile.role === "PROFESSOR"
  const archived = !!course.archivedAt
  const [confirm, setConfirm] = useState(false)
  const archive = useAction(() => send(session, base + "/archive", "POST"), [base, "/my-courses", "/catalog"], "Course archived.")
  const assessmentKind = ({ assignments: "ASSIGNMENT", quizzes: "QUIZ", exams: "EXAM" } as Record<string, AssessmentKind>)[section]

  return <section className="grid min-w-0 gap-5">
    <div className="flex flex-wrap items-start justify-between gap-4">
      <div className="min-w-0">
        <div className="flex flex-wrap items-center gap-2">
          <h1 className="wrap-anywhere text-2xl font-semibold sm:text-3xl">{course.title}</h1>
          {archived ? <Badge variant="outline">Archived</Badge> : <StatusBadge status={course.approval} />}
        </div>
        <p className="mt-1 text-sm text-muted-foreground">{course.professorName} · {course.semester} {course.year}</p>
        <p className="text-sm text-muted-foreground">{day(course.startDate)} – {day(course.endDate)}</p>
      </div>
      {canEdit({ course, session }) && <Dialog open={confirm} onOpenChange={setConfirm}>
        <DialogTrigger asChild><Button variant="outline">Archive course</Button></DialogTrigger>
        <DialogContent>
          <DialogHeader><DialogTitle>Archive this course?</DialogTitle>
            <DialogDescription>Enrollment and student participation close. Enrolled students can still view materials, discussions, and their grades.</DialogDescription>
          </DialogHeader>
          <DialogFooter>
            <Button variant="outline" onClick={() => setConfirm(false)}>Cancel</Button>
            <Button disabled={archive.isPending} onClick={() => void archive.mutateAsync().then(() => setConfirm(false), () => undefined)}>Archive course</Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>}
    </div>
    {course.approval !== "APPROVED"
      ? <Empty>{course.approval === "PENDING" ? "An IT administrator will review your course proposal." : "An IT administrator declined this course proposal."}</Empty>
      : <>
        <nav aria-label="Course sections" className="flex flex-wrap gap-2">
          {sections.map(([id, name]) => <RouteButton key={id} to={base + "/" + id} active={section === id}>{name}</RouteButton>)}
          {professor && <RouteButton to={base + "/enrollment"} active={section === "enrollment"}>Enrollment</RouteButton>}
        </nav>
        {section === "about" && <><CourseDetails key="about" course={course} session={session} section="about" />
          <Materials course={course} session={session} /></>}
        {section === "syllabus" && <CourseDetails key="syllabus" course={course} session={session} section="syllabus" />}
        {section === "calendar" && <CourseCalendar course={course} session={session} />}
        {assessmentKind && <CourseAssessments key={assessmentKind} course={course} session={session} kind={assessmentKind} />}
        {section === "conversations" && <ConversationsPage course={course} session={session} />}
        {section === "enrollment" && professor && <EnrollmentQueue course={course} session={session} />}
      </>}
  </section>
}

function CourseDetails({ course, session, section }: CourseProps & { section: "about" | "syllabus" }) {
  const base = "/courses/" + course.id
  const edit = useAction((text: string) => send(session, base, "PUT", { [section]: text }), [base, "/catalog"], "Course details saved.")
  const name = section === "about" ? "About" : "Syllabus"
  const [editing, setEditing] = useState(false)
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const text = String(new FormData(event.currentTarget).get("details") ?? "")
    void edit.mutateAsync(text).then(() => setEditing(false), () => undefined)
  }
  return <Panel title={name}>
    {editing ? <form className="grid gap-3" onSubmit={submit}>
      <Field label={name}><Textarea name="details" rows={8} defaultValue={course[section]} maxLength={section === "about" ? 16000 : 32000} /></Field>
      <div className="flex flex-wrap gap-2">
        <Button disabled={edit.isPending}>Save {name.toLowerCase()}</Button>
        <Button type="button" variant="outline" onClick={() => setEditing(false)}>Cancel</Button>
      </div>
    </form> : <>
      {course[section] ? <Text>{course[section]}</Text> : <Empty>The professor has not published {section === "about" ? "course details" : "a syllabus"}.</Empty>}
      {canEdit({ course, session }) && <Button className="justify-self-start" variant="outline" onClick={() => setEditing(true)}>Edit {name.toLowerCase()}</Button>}
    </>}
  </Panel>
}

function Materials({ course, session }: CourseProps) {
  const base = "/courses/" + course.id
  const materials = useResource<Material[]>(base + "/materials")
  const [params] = useSearchParams()
  const item = params.get("material")
  const [publishing, setPublishing] = useState(false)
  const [kind, setKind] = useState("LESSON")
  const publish = useAction((form: FormData) => send(session, base + "/materials", "POST", multipart({
    kind, title: form.get("title"), body: form.get("body"), url: form.get("url"), calendarAt: dateValue(form, "calendarAt"),
  }, form.get("file") as File | undefined)), [base + "/materials"], "Material published.")
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    void publish.mutateAsync(new FormData(event.currentTarget)).then(() => setPublishing(false), () => undefined)
  }
  const list = item ? materials.data?.filter((material) => material.id === item) : materials.data
  return <div className="grid gap-3">
    <div className="flex flex-wrap items-center justify-between gap-2">
      <h2 className="text-xl font-semibold">Teaching materials</h2>
      <div className="flex flex-wrap gap-2">
        {item && <RouteButton to={base + "/about"}>All materials</RouteButton>}
        {canEdit({ course, session }) && <Button variant="outline" onClick={() => setPublishing(!publishing)}>{publishing ? "Cancel" : "Publish material"}</Button>}
      </div>
    </div>
    {publishing && <Panel title="New material">
      <form className="grid gap-3 sm:grid-cols-2" onSubmit={submit}>
        <Field label="Type"><NativeSelect className="w-full" value={kind} onChange={(event) => setKind(event.target.value)}>
          <NativeSelectOption value="LESSON">Lesson</NativeSelectOption><NativeSelectOption value="ANNOUNCEMENT">Announcement</NativeSelectOption>
          <NativeSelectOption value="FILE">File</NativeSelectOption><NativeSelectOption value="LINK">Link</NativeSelectOption>
        </NativeSelect></Field>
        <Field label="Title"><Input name="title" required maxLength={200} /></Field>
        {kind === "LINK" && <Field label="URL"><Input name="url" type="url" required maxLength={2048} /></Field>}
        <Field label="Attachment"><Input name="file" type="file" required={kind === "FILE"} /></Field>
        <Field label="Add to calendar (optional)"><Input name="calendarAt" type="datetime-local" /></Field>
        <div className="sm:col-span-2"><Field label="Content"><Textarea name="body" rows={5} maxLength={32000} /></Field></div>
        <Button className="justify-self-start" disabled={publish.isPending}>Publish material</Button>
      </form>
    </Panel>}
    <Feedback loading={materials.isPending} error={materials.error} />
    {list?.length === 0 && <Empty>{item ? "This material is unavailable." : "There are no published teaching materials yet."}</Empty>}
    {list?.map((material) => <Panel key={material.id} title={material.title}>
      <Empty>{material.kind.charAt(0) + material.kind.slice(1).toLowerCase()} · {stamp(material.publishedAt)}</Empty>
      {material.body && <Text>{material.body}</Text>}
      <div className="flex flex-wrap gap-2">
        {material.url && <a className={buttonVariants({ variant: "outline" })} href={material.url} target="_blank" rel="noreferrer">Open link</a>}
        {material.fileId && <a className={buttonVariants({ variant: "outline" })} href={"/api" + base + "/materials/" + material.id + "/file"}>Download attachment</a>}
      </div>
    </Panel>)}
  </div>
}

function CourseAssessments({ course, session, kind }: CourseProps & { kind: AssessmentKind }) {
  const base = "/courses/" + course.id
  const records = useResource<Assessment[]>(base + "/assessments")
  const [authoring, setAuthoring] = useState(false)
  const list = records.data?.filter((record) => record.kind === kind)
  const label = kind === "QUIZ" ? "quiz" : kind.toLowerCase()
  return <div className="grid gap-3">
    <div className="flex flex-wrap items-center justify-between gap-2">
      <h2 className="text-xl font-semibold">{kind === "QUIZ" ? "Quizzes" : kind === "EXAM" ? "Exams" : "Assignments"}</h2>
      {canEdit({ course, session }) && <Button variant="outline" onClick={() => setAuthoring(!authoring)}>{authoring ? "Cancel" : "New " + label}</Button>}
    </div>
    {authoring && <AssessmentAuthor session={session} course={course.id} kind={kind} close={() => setAuthoring(false)} />}
    <Feedback loading={records.isPending} error={records.error} />
    {list?.length === 0 && <Empty>There are no published {kind === "QUIZ" ? "quizzes" : label + "s"} yet.</Empty>}
    <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
      {list?.map((record) => <Panel key={record.id} title={record.title}>
        <Empty>{record.durationMinutes ? record.durationMinutes + " minutes" : "Untimed"} · {record.maxMarks} marks</Empty>
        {record.closesAt && <Empty>Closes {stamp(record.closesAt)}</Empty>}
        <div><RouteButton to={base + "/assessment/" + record.id}>Open {label}</RouteButton></div>
      </Panel>)}
    </div>
  </div>
}

function EnrollmentQueue({ course, session }: CourseProps) {
  const path = "/courses/" + course.id + "/enrollments"
  const queue = useResource<Enrollment[]>(path)
  const review = useAction((input: { student: string; decision: "APPROVED" | "DECLINED" }) =>
    send(session, path + "/" + input.student, "POST", { decision: input.decision }), [path], "Enrollment reviewed.")
  return <Panel title="Enrollment requests">
    <Feedback loading={queue.isPending} error={queue.error} />
    {queue.data?.length === 0 && <Empty>There are no enrollment requests.</Empty>}
    {queue.data?.map((row) => <div key={row.studentId} className="flex flex-wrap items-center justify-between gap-3 border-b pb-3 last:border-0 last:pb-0">
      <div className="min-w-0"><p className="font-medium">{row.name}</p><Empty>{row.email} · Requested {stamp(row.requestedAt)}</Empty></div>
      <div className="flex flex-wrap items-center gap-2"><StatusBadge status={row.status} />
        {row.status === "PENDING" && !course.archivedAt && <>
          <Button size="sm" disabled={review.isPending} onClick={() => review.mutate({ student: row.studentId, decision: "APPROVED" })}>Approve</Button>
          <Button size="sm" variant="outline" disabled={review.isPending} onClick={() => review.mutate({ student: row.studentId, decision: "DECLINED" })}>Decline</Button>
        </>}
      </div>
    </div>)}
  </Panel>
}

function CourseCalendar({ course, session }: CourseProps) {
  const base = "/courses/" + course.id
  const meetings = useResource<Meeting[]>(base + "/meetings")
  const materials = useResource<Material[]>(base + "/materials")
  const assessments = useResource<Assessment[]>(base + "/assessments")
  const [selected, setSelected] = useState<Date>()
  const [params] = useSearchParams()
  const chosen = meetings.data?.find((meeting) => meeting.id === params.get("meeting"))
  const [planning, setPlanning] = useState(false)
  const events = [
    ...(meetings.data ?? []).map((item) => ({ id: item.id, title: item.title, date: item.startsAt, kind: "Class meeting", to: base + "/calendar?meeting=" + item.id })),
    ...(materials.data ?? []).flatMap((item) => item.calendarAt ? [{ id: item.id, title: item.title, date: item.calendarAt, kind: "Material", to: base + "/about?material=" + item.id }] : []),
    ...(assessments.data ?? []).flatMap((item) => [[item.opensAt, "Opens"], [item.closesAt, "Closes"]].flatMap(([date, label]) =>
      date ? [{ id: item.id + label, title: item.title, date, kind: label, to: base + "/assessment/" + item.id }] : [])),
  ].sort((first, second) => Date.parse(first.date) - Date.parse(second.date))
  const visible = events.filter((event) => !selected || new Date(event.date).toDateString() === selected.toDateString())
  function toggle() { setPlanning(!planning) }
  return <div className="grid min-w-0 gap-4">
    <div className="flex flex-wrap items-center justify-between gap-2">
      <h2 className="text-xl font-semibold">Calendar</h2>
      {canEdit({ course, session }) && <Button variant="outline" onClick={toggle}>{planning ? "Cancel" : "Schedule a class"}</Button>}
    </div>
    {planning && <MeetingForm course={course} session={session} close={() => setPlanning(false)} />}
    {chosen && <Panel title={chosen.title}>
      <Empty>{stamp(chosen.startsAt)} to {stamp(chosen.endsAt)}</Empty>
      {chosen.description && <Text>{chosen.description}</Text>}
      <div className="flex flex-wrap gap-2"><RouteButton to={base + "/conversations?thread=" + chosen.threadId}>Lecture discussion</RouteButton>
        <RouteButton to={base + "/calendar"}>Back to calendar</RouteButton></div>
    </Panel>}
    <Feedback loading={meetings.isPending || materials.isPending || assessments.isPending}
      error={meetings.error ?? materials.error ?? assessments.error} />
    <div className="grid min-w-0 items-start gap-4 md:grid-cols-[auto_minmax(0,1fr)]">
      <Calendar mode="single" selected={selected} onSelect={setSelected} className="max-w-full rounded-lg border"
        modifiers={{ scheduled: events.map((event) => new Date(event.date)) }}
        modifiersClassNames={{ scheduled: "font-bold underline" }} />
      <Panel title={selected ? new Intl.DateTimeFormat(undefined, { dateStyle: "medium" }).format(selected) : "Scheduled events"}>
        {selected && <Button className="justify-self-start" variant="outline" onClick={() => setSelected(undefined)}>Show all events</Button>}
        {visible.length === 0 && <Empty>No events scheduled.</Empty>}
        {visible.map((event) => <div key={event.id} className="flex flex-wrap items-center justify-between gap-2 border-b pb-2 last:border-0">
          <div className="min-w-0"><p className="font-medium wrap-anywhere">{event.title}</p><Empty>{event.kind} · {stamp(event.date)}</Empty></div>
          <RouteButton to={event.to}>Open</RouteButton>
        </div>)}
      </Panel>
    </div>
  </div>
}

function MeetingForm({ course, session, close }: CourseProps & { close: () => void }) {
  const path = "/courses/" + course.id + "/meetings"
  const [recurring, setRecurring] = useState(false)
  const schedule = useAction((form: FormData) => send(session, path, "POST", {
    title: form.get("title"), description: form.get("description"), startsAt: dateValue(form, "startsAt"),
    endsAt: dateValue(form, "endsAt"), zone: Intl.DateTimeFormat().resolvedOptions().timeZone,
    occurrences: recurring ? Number(form.get("occurrences")) : 1,
    repeatEveryWeeks: recurring ? Number(form.get("repeatEveryWeeks")) : 1,
  }), [path], "Class scheduled.")
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    void schedule.mutateAsync(new FormData(event.currentTarget)).then(close, () => undefined)
  }
  return <Panel title="Schedule a class">
    <form className="grid gap-3 sm:grid-cols-2" onSubmit={submit}>
      <Field label="Lecture title"><Input name="title" required maxLength={200} /></Field>
      <Field label="Repeat"><NativeSelect className="w-full" value={recurring ? "weekly" : "once"} onChange={(event) => setRecurring(event.target.value === "weekly")}>
        <NativeSelectOption value="once">Once</NativeSelectOption><NativeSelectOption value="weekly">Repeat by week</NativeSelectOption>
      </NativeSelect></Field>
      <Field label="Starts"><Input name="startsAt" type="datetime-local" required /></Field>
      <Field label="Ends"><Input name="endsAt" type="datetime-local" required /></Field>
      {recurring && <>
        <Field label="Every how many weeks"><Input name="repeatEveryWeeks" type="number" min={1} max={12} defaultValue={1} required /></Field>
        <Field label="Number of meetings"><Input name="occurrences" type="number" min={2} max={104} defaultValue={2} required /></Field>
      </>}
      <div className="sm:col-span-2"><Field label="Lecture details"><Textarea name="description" rows={4} maxLength={32000} /></Field></div>
      <Button className="justify-self-start" disabled={schedule.isPending}>Schedule class</Button>
    </form>
  </Panel>
}
