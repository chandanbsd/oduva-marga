import type { ReactNode } from "react"
import { Link } from "react-router-dom"
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert"
import { Badge } from "@/components/ui/badge"
import { buttonVariants } from "@/components/ui/button"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { Label } from "@/components/ui/label"
import type { AttemptState, Role, Status } from "@/lib/types"

export const roleNames: Record<Role, string> = {
  ADMIN: "IT administrator",
  PROFESSOR: "Professor",
  STUDENT: "Student",
}

export const attemptNames: Record<AttemptState, string> = {
  DRAFT: "In progress",
  PENDING_GRADING: "Grading in progress",
  AWAITING_REVIEW: "Awaiting professor review",
  READY: "Awaiting release",
  PUBLISHED: "Results published",
}

const statusNames: Record<Status, string> = { PENDING: "Pending", APPROVED: "Approved", DECLINED: "Declined" }

export function StatusBadge({ status }: { status: Status }) {
  return <Badge variant={status === "APPROVED" ? "default" : "secondary"}>{statusNames[status]}</Badge>
}

export function RouteButton({ to, children, active = false }: { to: string; children: ReactNode; active?: boolean }) {
  return <Link to={to} aria-current={active ? "page" : undefined}
    className={buttonVariants({ variant: active ? "default" : "outline", size: "sm" })}>{children}</Link>
}

export function Field({ label, children }: { label: string; children: ReactNode }) {
  return <Label className="grid min-w-0 gap-2"><span>{label}</span>{children}</Label>
}

export function Panel({ title, children }: { title: string; children: ReactNode }) {
  return <Card className="min-w-0">
    <CardHeader><CardTitle>{title}</CardTitle></CardHeader>
    <CardContent className="grid gap-4">{children}</CardContent>
  </Card>
}

export function Feedback({ error, loading }: { error?: Error | null; loading?: boolean }) {
  if (error) return <Alert variant="destructive"><AlertTitle>Request failed</AlertTitle>
    <AlertDescription>{error.message}</AlertDescription></Alert>
  if (loading) return <p role="status" className="text-sm text-muted-foreground">Loading…</p>
  return null
}

export function Empty({ children }: { children: ReactNode }) {
  return <p className="text-sm text-muted-foreground">{children}</p>
}

export function Text({ children }: { children: string }) {
  return <p className="whitespace-pre-wrap wrap-anywhere text-sm leading-relaxed">{children}</p>
}

export function stamp(value: string) {
  return new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeStyle: "short" }).format(new Date(value))
}

export function day(value: string) {
  return new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeZone: "UTC" }).format(new Date(value))
}
