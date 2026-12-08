import { useState } from "react"
import type { FormEvent } from "react"
import { Button } from "@/components/ui/button"
import { Input } from "@/components/ui/input"
import { NativeSelect, NativeSelectOption } from "@/components/ui/native-select"
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table"
import { day, Empty, Feedback, Field, Panel, roleNames, StatusBadge } from "@/components/shared"
import { send, useAction, useResource } from "@/lib/api"
import type { CourseSummary, Profile, Session } from "@/lib/types"

export function CourseApprovals({ session }: { session: Session }) {
  const queue = useResource<CourseSummary[]>("/course-approvals")
  const review = useAction((input: { id: string; decision: "APPROVED" | "DECLINED" }) =>
    send(session, "/course-approvals/" + input.id, "POST", { decision: input.decision }),
  ["/course-approvals"], "Course request reviewed.")
  const [pendingOnly, setPendingOnly] = useState(true)
  const rows = queue.data?.filter((course) => !pendingOnly || course.approval === "PENDING")
  return <section className="grid gap-4">
    <h1 className="text-2xl font-semibold">Course approvals</h1>
    <div className="flex flex-wrap gap-2">
      <Button variant={pendingOnly ? "default" : "outline"} onClick={() => setPendingOnly(true)}>Pending</Button>
      <Button variant={!pendingOnly ? "default" : "outline"} onClick={() => setPendingOnly(false)}>All requests</Button>
    </div>
    <Feedback loading={queue.isPending} error={queue.error} />
    {rows?.length === 0 && <Empty>{pendingOnly ? "No courses are awaiting approval." : "There are no course requests."}</Empty>}
    {!!rows?.length && <Table>
      <TableHeader><TableRow>
        <TableHead>Course</TableHead><TableHead>Professor</TableHead><TableHead>Dates</TableHead>
        <TableHead>Status</TableHead><TableHead>Decision</TableHead>
      </TableRow></TableHeader>
      <TableBody>{rows.map((course) => <TableRow key={course.id}>
        <TableCell className="font-medium">{course.title}<div className="text-muted-foreground">{course.semester} {course.year}</div></TableCell>
        <TableCell>{course.professorName}</TableCell><TableCell>{day(course.startDate)} – {day(course.endDate)}</TableCell>
        <TableCell><StatusBadge status={course.approval} /></TableCell>
        <TableCell>{course.approval === "PENDING" && <div className="flex gap-2">
          <Button size="sm" disabled={review.isPending} onClick={() => review.mutate({ id: course.id, decision: "APPROVED" })}>Approve</Button>
          <Button size="sm" variant="outline" disabled={review.isPending} onClick={() => review.mutate({ id: course.id, decision: "DECLINED" })}>Decline</Button>
        </div>}</TableCell>
      </TableRow>)}</TableBody>
    </Table>}
  </section>
}

export function AccountsPage({ session }: { session: Session }) {
  const accounts = useResource<Profile[]>("/accounts")
  const create = useAction((data: Record<string, FormDataEntryValue>) =>
    send(session, "/accounts", "POST", data), ["/accounts"], "Account created.")
  const [editing, setEditing] = useState<string | null>(null)
  async function addAccount(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    await create.mutateAsync(Object.fromEntries(new FormData(form))).then(() => form.reset(), () => undefined)
  }
  return <section className="grid gap-5">
    <h1 className="text-2xl font-semibold">Accounts</h1>
    <Panel title="Create account">
      <form onSubmit={addAccount} className="grid items-end gap-4 sm:grid-cols-2 lg:grid-cols-4">
        <Field label="Full name"><Input name="name" required maxLength={150} /></Field>
        <Field label="Email"><Input name="email" type="email" required maxLength={254} /></Field>
        <Field label="Role"><NativeSelect name="role" className="w-full">
          <NativeSelectOption value="STUDENT">Student</NativeSelectOption>
          <NativeSelectOption value="PROFESSOR">Professor</NativeSelectOption>
          <NativeSelectOption value="ADMIN">IT administrator</NativeSelectOption>
        </NativeSelect></Field>
        <Field label="Temporary password"><Input name="temporaryPassword" type="password" autoComplete="new-password" required minLength={14} maxLength={128} /></Field>
        <Button className="justify-self-start" disabled={create.isPending}>Create account</Button>
      </form>
      <Empty>Share the temporary password securely. The user changes it at first sign-in.</Empty>
    </Panel>
    <Feedback loading={accounts.isPending} error={accounts.error} />
    {accounts.data && <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
      {accounts.data.map((profile) => <Panel key={profile.id} title={profile.name}>
        <p className="text-sm wrap-anywhere">{profile.email}</p>
        <Empty>{roleNames[profile.role]} · {profile.enabled ? "Active" : "Disabled"}</Empty>
        {editing === profile.id
          ? <EditProfile session={session} profile={profile} close={() => setEditing(null)} />
          : <Button className="justify-self-start" variant="outline" onClick={() => setEditing(profile.id)}>Edit account</Button>}
      </Panel>)}
    </div>}
  </section>
}

function EditProfile({ session, profile, close }: { session: Session; profile: Profile; close: () => void }) {
  const edit = useAction((data: { name: string; enabled: boolean }) =>
    send(session, "/accounts/" + profile.id, "PUT", data), ["/accounts"], "Account updated.")
  function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    void edit.mutateAsync({ name: String(form.get("name")), enabled: form.get("enabled") !== "false" })
      .then(close, () => undefined)
  }
  return <form className="grid gap-3" onSubmit={save}>
    <Field label="Full name"><Input name="name" defaultValue={profile.name} maxLength={150} required /></Field>
    {session.profile.id !== profile.id && <Field label="Account status">
      <NativeSelect name="enabled" defaultValue={String(profile.enabled)}>
        <NativeSelectOption value="true">Active</NativeSelectOption><NativeSelectOption value="false">Disabled</NativeSelectOption>
      </NativeSelect>
    </Field>}
    <div className="flex gap-2">
      <Button disabled={edit.isPending}>Save account</Button>
      <Button type="button" variant="outline" onClick={close}>Cancel</Button>
    </div>
  </form>
}
