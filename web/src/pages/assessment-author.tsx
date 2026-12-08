import { useState } from "react"
import type { FormEvent } from "react"
import { Button } from "@/components/ui/button"
import { Input } from "@/components/ui/input"
import { NativeSelect, NativeSelectOption } from "@/components/ui/native-select"
import { Textarea } from "@/components/ui/textarea"
import { Empty, Field, Panel } from "@/components/shared"
import { dateValue, multipart, send, useAction } from "@/lib/api"
import type { AssessmentKind, QuestionKind, Session } from "@/lib/types"

type QuestionDraft = { key: string; kind: QuestionKind; text: string; maxMarks: string; choices: string; correct: string }

function newQuestion(): QuestionDraft {
  return { key: crypto.randomUUID(), kind: "WRITTEN", text: "", maxMarks: "1", choices: "", correct: "" }
}

function lines(value: string) {
  return value.split(/\r?\n/).map((line) => line.trim()).filter(Boolean)
}

export function AssessmentAuthor({ session, course, kind, close }: {
  session: Session; course: string; kind: AssessmentKind; close: () => void
}) {
  const path = "/courses/" + course + "/assessments"
  const [questions, setQuestions] = useState<QuestionDraft[]>(() => [newQuestion()])
  const [pdf, setPdf] = useState(false)
  const publish = useAction((form: FormData) => send(session, path, "POST", multipart({
    kind, format: pdf ? "PDF" : "QUESTIONS", title: form.get("title"), instructions: form.get("instructions"),
    opensAt: dateValue(form, "opensAt"), closesAt: dateValue(form, "closesAt"),
    durationMinutes: form.get("durationMinutes") ? Number(form.get("durationMinutes")) : null,
    releaseMode: form.get("releaseMode"), maxMarks: pdf ? Number(form.get("maxMarks")) : null,
    questions: pdf ? [] : questions.map((question) => ({
      kind: question.kind, text: question.text, maxMarks: Number(question.maxMarks),
      choices: question.kind === "CHOICE" ? lines(question.choices) : [],
      correct: question.kind === "WRITTEN" ? [] : lines(question.correct),
    })),
  }, form.get("prompt") as File | undefined)), [path], "Assessment published.")

  function change(key: string, patch: Partial<QuestionDraft>) {
    setQuestions((drafts) => drafts.map((question) => question.key === key ? { ...question, ...patch } : question))
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    void publish.mutateAsync(new FormData(event.currentTarget)).then(close, () => undefined)
  }

  return <Panel title={kind === "QUIZ" ? "New quiz" : kind === "EXAM" ? "New exam" : "New assignment"}>
    <form className="grid gap-4" onSubmit={submit}>
      <Field label="Title"><Input name="title" maxLength={200} required /></Field>
      <Field label="Instructions"><Textarea name="instructions" maxLength={32000} rows={4} /></Field>
      <div className="grid gap-3 sm:grid-cols-2">
        {kind !== "QUIZ" && <Field label="Response format"><NativeSelect className="w-full" value={pdf ? "PDF" : "QUESTIONS"}
          onChange={(event) => setPdf(event.target.value === "PDF")}>
          <NativeSelectOption value="QUESTIONS">In-app questions</NativeSelectOption>
          <NativeSelectOption value="PDF">PDF submission</NativeSelectOption>
        </NativeSelect></Field>}
        <Field label="Prompt attachment (optional)"><Input name="prompt" type="file" /></Field>
        <Field label="Opens (optional)"><Input name="opensAt" type="datetime-local" /></Field>
        <Field label="Closes (optional)"><Input name="closesAt" type="datetime-local" /></Field>
        <Field label="Time limit in minutes (optional)"><Input name="durationMinutes" type="number" min={1} max={10080} /></Field>
        <Field label="Automatic result release"><NativeSelect name="releaseMode" className="w-full">
          <NativeSelectOption value="HOLD">Hold for professor release</NativeSelectOption>
          <NativeSelectOption value="IMMEDIATE">Publish immediately after auto-grading</NativeSelectOption>
          <NativeSelectOption value="BACKGROUND">Grade in the background, then publish</NativeSelectOption>
        </NativeSelect></Field>
      </div>
      <Empty>Written answers and PDFs require professor review before results can be published.</Empty>
      {pdf ? <Field label="Maximum marks"><Input name="maxMarks" type="number" min={0.01} max={999999} step={0.01} required /></Field>
        : <div className="grid gap-3">
          {questions.map((question, index) => <fieldset key={question.key} className="grid min-w-0 gap-3 rounded-lg border p-3">
            <legend className="px-1 font-medium">Question {index + 1}</legend>
            <div className="grid gap-3 sm:grid-cols-2">
              <Field label="Question type"><NativeSelect className="w-full" value={question.kind}
                onChange={(event) => change(question.key, { kind: event.target.value as QuestionKind, choices: "", correct: "" })}>
                <NativeSelectOption value="WRITTEN">Written answer</NativeSelectOption>
                <NativeSelectOption value="CHOICE">Choice</NativeSelectOption>
                <NativeSelectOption value="TRUE_FALSE">True or false</NativeSelectOption>
              </NativeSelect></Field>
              <Field label="Maximum marks"><Input type="number" min={0.01} max={999999} step={0.01}
                value={question.maxMarks} onChange={(event) => change(question.key, { maxMarks: event.target.value })} required /></Field>
            </div>
            <Field label="Question text"><Textarea required maxLength={4000} value={question.text}
              onChange={(event) => change(question.key, { text: event.target.value })} /></Field>
            {question.kind === "CHOICE" && <div className="grid gap-3 sm:grid-cols-2">
              <Field label="Choices, one per line"><Textarea required value={question.choices}
                onChange={(event) => change(question.key, { choices: event.target.value })} /></Field>
              <Field label="Correct choices, one per line"><Textarea required value={question.correct}
                onChange={(event) => change(question.key, { correct: event.target.value })} /></Field>
            </div>}
            {question.kind === "TRUE_FALSE" && <Field label="Correct answer">
              <NativeSelect value={question.correct} required onChange={(event) => change(question.key, { correct: event.target.value })}>
                <NativeSelectOption value="">Choose answer</NativeSelectOption>
                <NativeSelectOption value="True">True</NativeSelectOption><NativeSelectOption value="False">False</NativeSelectOption>
              </NativeSelect>
            </Field>}
            {questions.length > 1 && <Button type="button" variant="outline" className="justify-self-start"
              onClick={() => setQuestions((drafts) => drafts.filter((draft) => draft.key !== question.key))}>Remove question</Button>}
          </fieldset>)}
          <Button className="justify-self-start" type="button" variant="outline" disabled={questions.length >= 100}
            onClick={() => setQuestions((drafts) => [...drafts, newQuestion()])}>Add question</Button>
        </div>}
      <Button className="justify-self-start" disabled={publish.isPending}>Publish assessment</Button>
    </form>
  </Panel>
}
