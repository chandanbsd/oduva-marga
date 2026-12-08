import { lazy, Suspense, useEffect, useState } from "react"
import { Moon, Sun } from "lucide-react"
import { Link, Navigate, Route, Routes } from "react-router-dom"
import { Button, buttonVariants } from "@/components/ui/button"
import { Toaster } from "@/components/ui/sonner"
import { Feedback, roleNames, RouteButton } from "@/components/shared"
import { ApiError, useResource } from "@/lib/api"
import type { Session } from "@/lib/types"
const AccountsPage = lazy(() => import("@/pages/admin").then((page) => ({ default: page.AccountsPage })))
const CourseApprovals = lazy(() => import("@/pages/admin").then((page) => ({ default: page.CourseApprovals })))
const Catalog = lazy(() => import("@/pages/catalog").then((page) => ({ default: page.Catalog })))
const MyCourses = lazy(() => import("@/pages/catalog").then((page) => ({ default: page.MyCourses })))
const CoursePage = lazy(() => import("@/pages/course").then((page) => ({ default: page.CoursePage })))
const AssessmentPage = lazy(() => import("@/pages/assessment").then((page) => ({ default: page.AssessmentPage })))
const GradePage = lazy(() => import("@/pages/assessment").then((page) => ({ default: page.GradePage })))

type Theme = "light" | "dark"

function initialTheme(): Theme {
  const saved = localStorage.getItem("classroom-theme")
  if (saved === "light" || saved === "dark") return saved
  return matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light"
}

export default function App() {
  const [theme, setTheme] = useState<Theme>(initialTheme)
  const session = useResource<Session>("/session")
  useEffect(() => {
    document.documentElement.classList.toggle("dark", theme === "dark")
    document.documentElement.style.colorScheme = theme
    localStorage.setItem("classroom-theme", theme)
  }, [theme])
  const profile = session.data?.profile
  const signedOut = session.error instanceof ApiError && session.error.status === 401
  return <>
    <a href="#main" className="sr-only focus:not-sr-only focus:absolute focus:z-10 focus:bg-background focus:p-3">Skip to content</a>
    <header className="border-b">
      <div className="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-3 px-4 py-3 sm:px-6">
        <Link className="text-lg font-semibold" to="/">Oduva Marga</Link>
        <div className="flex flex-wrap items-center gap-2">
          <Button variant="outline" size="icon" aria-label={theme === "light" ? "Use dark theme" : "Use light theme"}
            onClick={() => setTheme(theme === "light" ? "dark" : "light")}>
            {theme === "light" ? <Moon /> : <Sun />}
          </Button>
          {session.data && <form action="/logout" method="post">
            <input type="hidden" name="_csrf" value={session.data.csrfToken} />
            <Button type="submit" variant="ghost">Sign out</Button>
          </form>}
        </div>
      </div>
    </header>
    <main id="main" className="mx-auto grid max-w-7xl gap-6 px-4 py-6 sm:px-6">
      {session.isPending && <Feedback loading />}
      {!session.data && session.error && !signedOut && <Feedback error={session.error} />}
      {!session.data && session.error && <div className="grid max-w-md justify-items-start gap-3 py-8">
        <h1 className="text-2xl font-semibold">Sign in to Oduva Marga</h1>
        <p className="text-muted-foreground">Use the classroom account provided by your IT administrator.</p>
        {new URLSearchParams(location.search).get("login") === "failed" &&
          <p role="alert" className="text-destructive">Sign-in could not be completed. Try again.</p>}
        <a className={buttonVariants()} href="/oauth2/authorization/keycloak">Sign in</a>
      </div>}
      {session.data && profile && <>
        <div className="flex flex-wrap items-center justify-between gap-3">
          <nav aria-label="Main" className="flex flex-wrap gap-2">
            {profile.role === "ADMIN" ? <>
              <RouteButton to="/approvals">Course approvals</RouteButton>
              <RouteButton to="/accounts">Accounts</RouteButton>
            </> : <>
              <RouteButton to="/my-courses">My courses</RouteButton>
              {profile.role === "STUDENT" && <RouteButton to="/catalog">Course catalog</RouteButton>}
            </>}
          </nav>
          <p className="text-sm text-muted-foreground">{profile.name} · {roleNames[profile.role]}</p>
        </div>
        <Suspense fallback={<Feedback loading />}>
          <Routes>
            <Route path="/" element={<Navigate replace to={profile.role === "ADMIN" ? "/approvals" : "/my-courses"} />} />
            <Route path="/approvals" element={<CourseApprovals session={session.data} />} />
            <Route path="/accounts" element={<AccountsPage session={session.data} />} />
            <Route path="/catalog" element={<Catalog session={session.data} />} />
            <Route path="/my-courses" element={<MyCourses session={session.data} />} />
            <Route path="/courses/:courseId/:section?" element={<CoursePage session={session.data} />} />
            <Route path="/courses/:courseId/assessment/:assessmentId" element={<AssessmentPage session={session.data} />} />
            <Route path="/courses/:courseId/assessment/:assessmentId/submissions/:attemptId" element={<GradePage session={session.data} />} />
            <Route path="*" element={<Navigate replace to="/" />} />
          </Routes>
        </Suspense>
      </>}
    </main>
    <Toaster theme={theme} />
  </>
}
