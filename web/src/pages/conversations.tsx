import { useEffect, useState } from "react"
import type { FormEvent } from "react"
import { useQuery, useQueryClient } from "@tanstack/react-query"
import { useSearchParams } from "react-router-dom"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { NativeSelect, NativeSelectOption } from "@/components/ui/native-select"
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table"
import { Textarea } from "@/components/ui/textarea"
import { Empty, Feedback, Field, Panel, stamp, Text } from "@/components/shared"
import { request, send, useAction } from "@/lib/api"
import type { Course, Discussion, Scope, Session, Thread } from "@/lib/types"

const scopes: Record<Scope, string> = {
  COURSE: "General", LECTURE: "Lecture", ASSIGNMENT: "Assignment", SUBMISSION: "Submission",
}

export function ConversationsPage({ course, session }: { course: Course; session: Session }) {
  const path = "/courses/" + course.id + "/conversations"
  const [params, setParams] = useSearchParams()
  const thread = params.get("thread")
  const threads = useQuery({
    queryKey: [path],
    queryFn: ({ signal }) => request<Thread[]>(path, { signal }),
    refetchInterval: 10000,
  })
  const [scope, setScope] = useState("ALL")
  const [visibility, setVisibility] = useState("ALL")
  const [unread, setUnread] = useState(false)
  const visible = threads.data?.filter((item) => {
    const privacy = item.scope === "SUBMISSION" ? "PRIVATE" : "CLASS"
    return (scope === "ALL" || scope === item.scope) && (visibility === "ALL" || visibility === privacy)
      && (!unread || item.unread)
  })

  return <div className="grid min-w-0 gap-4">
    <h2 className="text-xl font-semibold">Conversations</h2>
    {thread ? <DiscussionPage key={thread} course={course} session={session} id={thread} path={path}
      back={() => setParams({})} /> : <>
      <div className="grid gap-3 sm:grid-cols-3">
        <Field label="Scope"><NativeSelect value={scope} className="w-full" onChange={(event) => setScope(event.target.value)}>
          <NativeSelectOption value="ALL">All scopes</NativeSelectOption>
          {Object.entries(scopes).map(([key, title]) => <NativeSelectOption key={key} value={key}>{title}</NativeSelectOption>)}
        </NativeSelect></Field>
        <Field label="Visibility"><NativeSelect value={visibility} className="w-full" onChange={(event) => setVisibility(event.target.value)}>
          <NativeSelectOption value="ALL">All conversations</NativeSelectOption>
          <NativeSelectOption value="CLASS">Shared with class</NativeSelectOption>
          <NativeSelectOption value="PRIVATE">Private</NativeSelectOption>
        </NativeSelect></Field>
        <Field label="Read status"><NativeSelect value={String(unread)} className="w-full" onChange={(event) => setUnread(event.target.value === "true")}>
          <NativeSelectOption value="false">All</NativeSelectOption><NativeSelectOption value="true">Unread</NativeSelectOption>
        </NativeSelect></Field>
      </div>
      <Feedback loading={threads.isPending} error={threads.error} />
      {visible?.length === 0 && <Empty>No conversations match these filters.</Empty>}
      {!!visible?.length && <Table>
        <TableHeader><TableRow><TableHead>Conversation</TableHead><TableHead>Scope</TableHead><TableHead>Visibility</TableHead><TableHead>Last activity</TableHead></TableRow></TableHeader>
        <TableBody>{visible.map((item) => <TableRow key={item.id}>
          <TableCell><Button size="sm" variant="link" className="h-auto max-w-64 justify-start whitespace-normal break-words px-0 text-left"
            onClick={() => setParams({ thread: item.id })}>{item.title}</Button>{item.unread && <Badge className="ml-2">Unread</Badge>}</TableCell>
          <TableCell>{scopes[item.scope]}</TableCell><TableCell>{item.scope === "SUBMISSION" ? "Private" : "Class"}</TableCell>
          <TableCell>{item.lastActivity ? stamp(item.lastActivity) : "No posts"}</TableCell>
        </TableRow>)}</TableBody>
      </Table>}
    </>}
  </div>
}

function DiscussionPage({ id, path, session, course, back }: {
  id: string; path: string; session: Session; course: Course; back: () => void
}) {
  const client = useQueryClient()
  const threadPath = path + "/" + id
  const [before, setBefore] = useState<number>()
  const discussion = useQuery({
    queryKey: [threadPath, before],
    queryFn: ({ signal }) => request<Discussion>(threadPath + (before ? "?before=" + before : ""), { signal }),
    refetchInterval: before ? false : 8000,
  })
  const post = useAction((body: string) => send(session, threadPath + "/messages", "POST", { body }),
    [threadPath, path])
  const thread = discussion.data?.thread
  const latest = !before ? discussion.data?.messages.at(-1)?.id : undefined
  const isUnread = thread?.unread
  const csrfToken = session.csrfToken
  const csrfHeader = session.csrfHeader
  useEffect(() => {
    if (!latest || !isUnread) return
    const headers = { [csrfHeader]: csrfToken, "Content-Type": "application/json" }
    void request(threadPath + "/read", { method: "POST", headers, body: JSON.stringify({ through: latest }) })
      .then(() => client.invalidateQueries({ queryKey: [path] }), () => undefined)
  }, [latest, isUnread, threadPath, path, csrfToken, csrfHeader, client])

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    void post.mutateAsync(String(new FormData(form).get("message"))).then(() => {
      form.reset()
      setBefore(undefined)
    }, () => undefined)
  }

  return <div className="grid gap-3">
    <Button className="justify-self-start" variant="outline" onClick={back}>All conversations</Button>
    <Feedback error={discussion.error} loading={discussion.isPending} />
    {thread && discussion.data && <Panel title={thread.title}>
      <Badge variant="outline" className="justify-self-start">{thread.scope === "SUBMISSION" ? "Private submission" : scopes[thread.scope]}</Badge>
      {discussion.data.messages.length === 0 && <Empty>No messages yet.</Empty>}
      <div className="flex flex-wrap gap-2">
        {discussion.data.hasEarlier && <Button size="sm" variant="outline"
          onClick={() => setBefore(discussion.data.messages[0].id)}>Earlier messages</Button>}
        {before && <Button variant="outline" size="sm" onClick={() => setBefore(undefined)}>Latest messages</Button>}
      </div>
      <ol className="grid gap-3">{discussion.data.messages.map((message) =>
        <li className="grid gap-1 rounded-lg border p-3" key={message.id}>
          <p className="text-sm"><strong>{message.author}</strong> · {stamp(message.sentAt)}</p>
          <Text>{message.body}</Text>
        </li>)}</ol>
      {(!course.archivedAt || (session.profile.role === "PROFESSOR" && thread.scope === "SUBMISSION")) &&
        <form className="grid gap-3" onSubmit={submit}>
          <Field label="Reply"><Textarea name="message" required maxLength={12000} rows={3} /></Field>
          <Button className="justify-self-start" disabled={post.isPending}>Post reply</Button>
        </form>}
    </Panel>}
  </div>
}
