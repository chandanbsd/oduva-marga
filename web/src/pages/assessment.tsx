import { useEffect, useEffectEvent, useRef, useState } from "react"
import type { FormEvent } from "react"
import { useQuery, useQueryClient } from "@tanstack/react-query"
import { useParams } from "react-router-dom"
import { toast } from "sonner"
import { Badge } from "@/components/ui/badge"
import { Button, buttonVariants } from "@/components/ui/button"
import { Checkbox } from "@/components/ui/checkbox"
import { Input } from "@/components/ui/input"
import { RadioGroup, RadioGroupItem } from "@/components/ui/radio-group"
import { Textarea } from "@/components/ui/textarea"
import { attemptNames, Empty, Feedback, Field, Panel, RouteButton, stamp, Text } from "@/components/shared"
import { ApiError, request, send, useAction, useResource } from "@/lib/api"
import type { Assessment, Attempt, Course, Question, Session, Submission } from "@/lib/types"

type Answers = Record<string, string[]>

function section(assessment: Assessment) {
  return assessment.kind === "QUIZ" ? "quizzes" : assessment.kind === "EXAM" ? "exams" : "assignments"
}

export function AssessmentPage({ session }: { session: Session }) {
  const { courseId, assessmentId } = useParams()
  const coursePath = "/courses/" + courseId
  const path = coursePath + "/assessments/" + assessmentId
  const course = useResource<Course>(coursePath)
  const assessment = useResource<Assessment>(path)
  if (!course.data || !assessment.data) {
    return <Feedback error={course.error ?? assessment.error} loading={course.isPending || assessment.isPending} />
  }
  const record = assessment.data
  const courseData = course.data
  return <section className="grid min-w-0 gap-4">
    <div className="flex flex-wrap gap-2"><RouteButton to={coursePath + "/" + section(record)}>Back to {section(record)}</RouteButton>
      {record.threadId && <RouteButton to={coursePath + "/conversations?thread=" + record.threadId}>Class discussion</RouteButton>}
    </div>
    <h1 className="wrap-anywhere text-2xl font-semibold">{record.title}</h1>
    <div className="flex flex-wrap gap-2">
      <Badge variant="outline">{record.durationMinutes ? record.durationMinutes + " minutes" : "Untimed"}</Badge>
      <Badge variant="outline">{record.maxMarks} marks</Badge>
      <Badge variant="outline">{record.format === "PDF" ? "PDF submission" : "In-app questions"}</Badge>
    </div>
    {record.opensAt && <Empty>Opens {stamp(record.opensAt)}</Empty>}
    {record.closesAt && <Empty>Closes {stamp(record.closesAt)}</Empty>}
    {session.profile.role === "PROFESSOR"
      ? <InstructorAssessment path={path} record={record} coursePath={coursePath} />
      : <StudentAssessment key={record.id} path={path} record={record} course={courseData} session={session} />}
  </section>
}

function InstructorAssessment({ path, record, coursePath }: { path: string; record: Assessment; coursePath: string }) {
  const questions = useResource<Question[]>(path + "/questions")
  const submissions = useResource<Submission[]>(path + "/submissions")
  return <>
    <Panel title="Assessment">
      {record.instructions && <Text>{record.instructions}</Text>}
      {record.promptFileId && <div><a className={buttonVariants({ variant: "outline" })} href={"/api" + path + "/prompt"}>Download prompt</a></div>}
      <Feedback error={questions.error} loading={questions.isPending} />
      {questions.data?.map((question) => <div className="grid gap-1 border-t pt-3" key={question.id}>
        <Text>{question.position + ". " + question.text}</Text>
        <Empty>{question.maxMarks} marks{question.correct.length ? " · Correct: " + question.correct.join(", ") : ""}</Empty>
      </div>)}
    </Panel>
    <Panel title="Submissions">
      <Feedback error={submissions.error} loading={submissions.isPending} />
      {submissions.data?.length === 0 && <Empty>No submissions yet.</Empty>}
      {submissions.data?.map((row) => <div className="flex flex-wrap items-center justify-between gap-2 border-b pb-3 last:border-0" key={row.id}>
        <div><p className="font-medium">{row.name}</p><Empty>{attemptNames[row.state]} · {stamp(row.endedAt)}</Empty></div>
        <RouteButton to={coursePath + "/assessment/" + record.id + "/submissions/" + row.id}>Review submission</RouteButton>
      </div>)}
    </Panel>
  </>
}

function StudentAssessment({ path, record, session, course }: {
  path: string; record: Assessment; session: Session; course: Course
}) {
  const key = path + "/attempt"
  const attempt = useQuery({
    queryKey: [key],
    queryFn: async ({ signal }) => (await request<Attempt | undefined>(key, { signal })) ?? null,
    refetchInterval: (query) => query.state.data && query.state.data.state !== "PUBLISHED" ? 3000 : false,
  })
  const start = useAction(() => send(session, key, "POST"), [key])
  const [now, setNow] = useState(Date.now)
  useEffect(() => {
    const interval = window.setInterval(() => setNow(Date.now()), 1000)
    return () => window.clearInterval(interval)
  }, [])
  const view = attempt.data
  if (attempt.isPending || attempt.error) return <Feedback loading={attempt.isPending} error={attempt.error} />
  const beforeOpen = record.opensAt && Date.parse(record.opensAt) > now
  const closed = record.closesAt && Date.parse(record.closesAt) <= now
  const frozen = !!course.archivedAt
  if (!view) return <Panel title="Your attempt">
    {frozen ? <Empty>This course has been archived.</Empty> : beforeOpen ? <Empty>This assessment has not opened yet.</Empty>
      : closed ? <Empty>This assessment is closed.</Empty>
      : <>
        {record.durationMinutes && <p className="text-sm">
          The countdown starts when you start. You have up to {record.durationMinutes} minutes{record.closesAt ? " or until the closing time, whichever comes first" : ""}.
        </p>}
        <Button className="justify-self-start" onClick={() => start.mutate()} disabled={start.isPending}>Start assessment</Button>
      </>}
  </Panel>
  const discussion = "/courses/" + course.id + "/conversations?thread=" + view.threadId
  return <>
    {view.state === "DRAFT" && !frozen
      ? <AttemptEditor key={view.id} initial={view} record={record} path={path} session={session} />
      : <AttemptResult view={view} record={record} path={path} />}
    <div><RouteButton to={discussion}>Private submission discussion</RouteButton></div>
  </>
}

function AttemptEditor({ initial, record, path, session }: {
  initial: Attempt; record: Assessment; path: string; session: Session
}) {
  const queryClient = useQueryClient()
  const key = path + "/attempt"
  const [draft, setDraft] = useState<Answers>(() => Object.fromEntries(initial.answers.map((answer) => [answer.questionId, answer.response])))
  const [savedDraft, setSavedDraft] = useState(draft)
  const [file, setFile] = useState<File>()
  const [busy, setBusy] = useState(false)
  const [syncError, setSyncError] = useState<Error | null>(null)
  const [remaining, setRemaining] = useState(() => secondsUntilCutoff(initial, 0))
  const inFlight = useRef(false)
  const version = useRef(initial.version)
  const deadlinePassed = remaining !== null && remaining <= 0
  const dirty = draft !== savedDraft || !!file
  useEffect(() => {
    if (!initial.cutoffAt) return
    const offset = Date.parse(initial.serverTime) - Date.now()
    const interval = window.setInterval(() => setRemaining(secondsUntilCutoff(initial, offset)), 250)
    return () => window.clearInterval(interval)
  }, [initial])

  async function sync(submit: boolean) {
    if (inFlight.current || deadlinePassed) return
    inFlight.current = true
    setBusy(true)
    setSyncError(null)
    const snapshot = draft
    const upload = file
    try {
      let updated: Attempt | undefined
      if (upload) {
        const data = new FormData()
        data.set("file", upload)
        data.set("version", new Blob([JSON.stringify(version.current)], { type: "application/json" }))
        updated = await send<Attempt>(session, key + "/pdf", "PUT", data)
        version.current = updated.version
        if (updated.state === "DRAFT") {
          setFile((selected) => selected === upload ? undefined : selected)
        }
      }
      if (!updated || (submit && updated.state === "DRAFT")) {
        updated = await send<Attempt>(session, key + (submit ? "/submit" : ""), submit ? "POST" : "PUT",
          { version: version.current, answers: snapshot })
        version.current = updated.version
      }
      if (updated) {
        queryClient.setQueryData([key], updated)
        setSavedDraft(snapshot)
        if (submit && updated.state !== "DRAFT") toast.success("Attempt submitted.")
      }
    } catch (error) {
      setSyncError(error instanceof Error ? error : new Error("The draft could not be saved."))
    } finally {
      inFlight.current = false
      setBusy(false)
    }
  }

  const autoSave = useEffectEvent(() => {
    if (dirty && !(syncError instanceof ApiError && syncError.status === 409)) void sync(false)
  })
  useEffect(() => {
    const interval = window.setInterval(() => autoSave(), 10000)
    return () => window.clearInterval(interval)
  }, [])

  return <>
    <div className="sticky top-0 z-10 flex flex-wrap items-center justify-between gap-2 rounded-md border bg-background p-3">
      <div className="flex flex-wrap items-center gap-2">
        {record.durationMinutes && remaining !== null && <Badge variant={remaining < 60 ? "destructive" : "default"}>
          <span role="timer">Time left {elapsedLabel(remaining)}</span>
        </Badge>}
        <span role="status" className="text-sm text-muted-foreground">
          {deadlinePassed ? "The server is finalizing the saved draft." : busy ? "Syncing…" : dirty ? "Unsaved changes"
            : initial.savedAt ? "Saved " + stamp(initial.savedAt) : "Draft started"}
        </span>
      </div>
      <div className="flex flex-wrap gap-2">
        <Button variant="outline" disabled={busy || deadlinePassed} onClick={() => void sync(false)}>Save</Button>
        <Button disabled={busy || deadlinePassed} onClick={() => void sync(true)}>Submit</Button>
      </div>
    </div>
    {syncError && <Feedback error={syncError} />}
    <Panel title="Your answers">
      {initial.instructions && <Text>{initial.instructions}</Text>}
      {record.promptFileId && <div><a className={buttonVariants({ variant: "outline" })} href={"/api" + path + "/prompt"}>Download prompt</a></div>}
      {record.format === "PDF"
        ? <>
          <Field label="PDF answer"><Input type="file" accept="application/pdf,.pdf" disabled={deadlinePassed || busy}
            onChange={(event) => setFile(event.target.files?.[0])} /></Field>
          {initial.pdfName && <Empty>Saved PDF: {initial.pdfName}</Empty>}
          <Empty>Choose a PDF of up to 16 MB. Save keeps it as a draft.</Empty>
        </>
        : initial.questions.map((question) => <QuestionField key={question.id} question={question}
          selected={draft[question.id] ?? []} disabled={deadlinePassed}
          change={(response) => setDraft((previous) => ({ ...previous, [question.id]: response }))} />)}
    </Panel>
  </>
}

function secondsUntilCutoff(attempt: Attempt, offset: number) {
  return attempt.cutoffAt ? Math.max(0, Math.ceil((Date.parse(attempt.cutoffAt) - Date.now() - offset) / 1000)) : null
}

function elapsedLabel(seconds: number) {
  const hours = Math.floor(seconds / 3600)
  const minutes = Math.floor((seconds % 3600) / 60)
  const remainder = seconds % 60
  return (hours ? hours + ":" : "") + String(minutes).padStart(2, "0") + ":" + String(remainder).padStart(2, "0")
}

function QuestionField({ question, selected, disabled, change }: {
  question: Question; selected: string[]; disabled: boolean; change: (value: string[]) => void
}) {
  const heading = question.position + ". " + question.text + " (" + question.maxMarks + " marks)"
  return <fieldset className="grid min-w-0 gap-3 rounded-lg border p-3" disabled={disabled}>
    <legend className="max-w-full px-1 font-medium wrap-anywhere">{heading}</legend>
    {question.kind === "WRITTEN" && <Field label="Your answer">
      <Textarea rows={5} maxLength={12000} value={selected[0] ?? ""} onChange={(event) => change([event.target.value])} />
    </Field>}
    {question.kind === "TRUE_FALSE" && <RadioGroup aria-label={heading} value={selected[0] ?? ""} onValueChange={(value) => change([value])}>
      {question.choices.map((choice) => <label key={choice} className="flex items-center gap-2">
        <RadioGroupItem value={choice} />{choice}
      </label>)}
    </RadioGroup>}
    {question.kind === "CHOICE" && question.choices.map((choice) => <label key={choice} className="flex items-start gap-2 wrap-anywhere">
      <Checkbox checked={selected.includes(choice)} onCheckedChange={(checked) =>
        change(checked === true ? [...selected, choice] : selected.filter((item) => item !== choice))} />
      {choice}
    </label>)}
  </fieldset>
}

function AttemptResult({ view, record, path, instructor = false }: {
  view: Attempt; record: Assessment; path: string; instructor?: boolean
}) {
  const visibleMarks = instructor || view.state === "PUBLISHED"
  return <Panel title={attemptNames[view.state]}>
    {view.endedAt && <Empty>Submitted {stamp(view.endedAt)}</Empty>}
    {visibleMarks && view.totalMarks !== null && <p className="font-semibold">Total: {view.totalMarks} / {record.maxMarks}</p>}
    {view.pdfName && <div><a className={buttonVariants({ variant: "outline" })} href={"/api" + path + "/submissions/" + view.id + "/pdf"}>
      Download {view.pdfName}</a></div>}
    {view.questions.map((question) => {
      const answer = view.answers.find((item) => item.questionId === question.id)
      return <div className="grid gap-1 border-t pt-3" key={question.id}>
        <p className="font-medium wrap-anywhere">{question.position}. {question.text}</p>
        <Text>{answer?.response.join("\n") || "No answer"}</Text>
        {visibleMarks && answer?.marks != null && <Empty>{answer.marks} / {question.maxMarks} marks</Empty>}
        {instructor && question.correct.length > 0 && <Empty>Correct: {question.correct.join(", ")}</Empty>}
      </div>
    })}
    {visibleMarks && view.feedback && <div><p className="font-medium">Feedback</p><Text>{view.feedback}</Text></div>}
  </Panel>
}

export function GradePage({ session }: { session: Session }) {
  const { courseId, assessmentId, attemptId } = useParams()
  const coursePath = "/courses/" + courseId
  const path = coursePath + "/assessments/" + assessmentId
  const record = useResource<Assessment>(path)
  const view = useResource<Attempt>(path + "/submissions/" + attemptId)
  if (!record.data || !view.data) return <Feedback error={record.error ?? view.error} loading={record.isPending || view.isPending} />
  return <section className="grid gap-4">
    <div className="flex flex-wrap gap-2">
      <RouteButton to={coursePath + "/assessment/" + assessmentId}>Back to assessment</RouteButton>
      <RouteButton to={coursePath + "/conversations?thread=" + view.data.threadId}>Private submission discussion</RouteButton>
    </div>
    <h1 className="text-2xl font-semibold">{record.data.title} submission</h1>
    <AttemptResult view={view.data} record={record.data} path={path} instructor />
    {(view.data.state === "AWAITING_REVIEW" || view.data.state === "READY") &&
      <GradeForm key={view.data.id} session={session} path={path} record={record.data} view={view.data} />}
  </section>
}

function GradeForm({ session, path, record, view }: {
  session: Session; path: string; record: Assessment; view: Attempt
}) {
  const resource = path + "/submissions/" + view.id
  const written = view.questions.filter((question) => question.kind === "WRITTEN")
  const grade = useAction((input: { data: FormData; publish: boolean }) => send(session, resource + "/grade", "PUT", {
    marks: Object.fromEntries(written.map((question) => [question.id, Number(input.data.get(question.id))])),
    pdfMarks: record.format === "PDF" ? Number(input.data.get("pdfMarks")) : null,
    feedback: input.data.get("feedback"), publish: input.publish,
  }), [resource, path + "/submissions"], "Grade saved.")
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const button = (event.nativeEvent as SubmitEvent).submitter as HTMLButtonElement | null
    grade.mutate({ data: new FormData(event.currentTarget), publish: button?.value === "publish" })
  }
  return <Panel title="Review grade">
    <form className="grid gap-3" onSubmit={submit}>
      {record.format === "PDF" && <Field label={"Total marks (out of " + record.maxMarks + ")"}>
        <Input type="number" name="pdfMarks" min={0} max={record.maxMarks} step={0.01} defaultValue={view.totalMarks ?? undefined} required />
      </Field>}
      {written.map((question) => <Field key={question.id} label={"Question " + question.position + " marks (out of " + question.maxMarks + ")"}>
        <Input type="number" name={question.id} min={0} max={question.maxMarks} step={0.01}
          defaultValue={view.answers.find((answer) => answer.questionId === question.id)?.marks ?? undefined} required />
      </Field>)}
      <Field label="Feedback"><Textarea name="feedback" maxLength={16000} rows={4} defaultValue={view.feedback} /></Field>
      <div className="flex flex-wrap gap-2">
        <Button type="submit" variant="outline" disabled={grade.isPending}>Save grade</Button>
        <Button type="submit" value="publish" disabled={grade.isPending}>Publish result</Button>
      </div>
    </form>
  </Panel>
}
