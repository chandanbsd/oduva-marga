import { useState } from "react"
import type { FormEvent } from "react"
import { Button } from "@/components/ui/button"
import { Badge } from "@/components/ui/badge"
import { Input } from "@/components/ui/input"
import { day, Empty, Feedback, Field, Panel, RouteButton, StatusBadge, Text } from "@/components/shared"
import { send, useAction, useResource } from "@/lib/api"
import type { CourseSummary, Session } from "@/lib/types"

export function Catalog({ session }: { session: Session }) {
  const catalog = useResource<CourseSummary[]>("/catalog")
  const [query, setQuery] = useState("")
  const enroll = useAction((id: string) => send(session, "/courses/" + id + "/enrollments", "POST"),
    ["/catalog", "/my-courses"], "Enrollment requested.")
  const courses = catalog.data?.filter((course) =>
    [course.title, course.professorName, course.semester, course.year].join(" ").toLowerCase().includes(query.trim().toLowerCase()))
  return <section className="grid gap-4">
    <h1 className="text-2xl font-semibold">Course catalog</h1>
    <div className="max-w-md"><Field label="Search by course, professor, or semester">
      <Input type="search" value={query} onChange={(event) => setQuery(event.target.value)} />
    </Field></div>
    <Feedback loading={catalog.isPending} error={catalog.error} />
    {courses?.length === 0 && <Empty>No courses match your search.</Empty>}
    <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
      {courses?.map((course) => <CourseCard key={course.id} course={course}>
        {course.enrollmentStatus && <StatusBadge status={course.enrollmentStatus} />}
        {course.enrollmentStatus === "APPROVED" && <RouteButton to={"/courses/" + course.id}>Open course</RouteButton>}
        {!course.enrollmentStatus && !course.archivedAt &&
          <Button size="sm" disabled={enroll.isPending} onClick={() => enroll.mutate(course.id)}>Request enrollment</Button>}
      </CourseCard>)}
    </div>
  </section>
}

export function MyCourses({ session }: { session: Session }) {
  const courses = useResource<CourseSummary[]>("/my-courses")
  const [showProposal, setShowProposal] = useState(false)
  const propose = useAction((form: FormData) => send(session, "/courses", "POST", {
    title: form.get("title"), semester: form.get("semester"), year: Number(form.get("year")),
    startDate: form.get("startDate"), endDate: form.get("endDate"),
  }), ["/my-courses"], "Course submitted for approval.")

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    void propose.mutateAsync(new FormData(event.currentTarget)).then(() => setShowProposal(false), () => undefined)
  }
  const professor = session.profile.role === "PROFESSOR"
  return <section className="grid gap-4">
    <div className="flex flex-wrap items-center justify-between gap-3">
      <h1 className="text-2xl font-semibold">My courses</h1>
      {professor && <Button variant={showProposal ? "outline" : "default"} onClick={() => setShowProposal(!showProposal)}>
        {showProposal ? "Cancel proposal" : "Propose a course"}
      </Button>}
    </div>
    {showProposal && <Panel title="Course proposal">
      <form className="grid gap-4 sm:grid-cols-2" onSubmit={submit}>
        <Field label="Course title"><Input name="title" required maxLength={200} /></Field>
        <Field label="Semester"><Input name="semester" required maxLength={40} placeholder="Fall" /></Field>
        <Field label="Year"><Input name="year" type="number" min={1900} max={9999} defaultValue={new Date().getFullYear()} required /></Field>
        <Field label="Start date"><Input name="startDate" type="date" required /></Field>
        <Field label="End date"><Input name="endDate" type="date" required /></Field>
        <Button className="self-end justify-self-start" disabled={propose.isPending}>Submit for approval</Button>
      </form>
    </Panel>}
    <Feedback loading={courses.isPending} error={courses.error} />
    {courses.data?.length === 0 && <Empty>{professor ? "Your course proposals will appear here." : "Your enrollment requests and courses will appear here."}</Empty>}
    <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
      {courses.data?.map((course) => <CourseCard key={course.id} course={course}>
        <StatusBadge status={professor ? course.approval : course.enrollmentStatus ?? "PENDING"} />
        {(professor || course.enrollmentStatus === "APPROVED") &&
          <RouteButton to={"/courses/" + course.id}>Open course</RouteButton>}
      </CourseCard>)}
    </div>
  </section>
}

function CourseCard({ course, children }: { course: CourseSummary; children: React.ReactNode }) {
  return <Panel title={course.title}>
    <p className="text-sm">{course.professorName} · {course.semester} {course.year}</p>
    <Empty>{day(course.startDate)} – {day(course.endDate)}</Empty>
    {course.summary && <Text>{course.summary}</Text>}
    <div className="flex flex-wrap items-center gap-2">
      {course.archivedAt && <Badge variant="outline">Archived</Badge>}{children}
    </div>
  </Panel>
}
