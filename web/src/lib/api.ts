import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query"
import { toast } from "sonner"
import type { Session } from "./types"

export class ApiError extends Error {
  readonly status: number

  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

export async function request<T>(path: string, options: RequestInit = {}): Promise<T> {
  const response = await fetch("/api" + path, { ...options, credentials: "same-origin" })
  if (!response.ok) {
    const problem = await response.json().catch(() => null) as { detail?: string; message?: string } | null
    const fallback = response.status === 401
      ? "Your session has ended. Sign in again to continue."
      : response.status === 403 ? "You do not have access to this action." : "The request could not be completed."
    throw new ApiError(response.status, problem?.detail ?? problem?.message ?? fallback)
  }
  const body = await response.text()
  return body ? JSON.parse(body) as T : undefined as T
}

export function send<T>(session: Session, path: string, method: "POST" | "PUT", data?: unknown) {
  const headers = new Headers({ [session.csrfHeader]: session.csrfToken })
  let body: BodyInit | undefined
  if (data instanceof FormData) {
    body = data
  } else if (data !== undefined) {
    headers.set("Content-Type", "application/json")
    body = JSON.stringify(data)
  }
  return request<T>(path, { method, headers, body })
}

export function useResource<T>(path: string, enabled = true) {
  return useQuery({
    queryKey: [path],
    queryFn: ({ signal }) => request<T>(path, { signal }),
    enabled,
  })
}

export function useAction<T>(action: (input: T) => Promise<unknown>, refresh: string[], message?: string) {
  const client = useQueryClient()
  return useMutation({
    mutationFn: action,
    onSuccess: async () => {
      await Promise.all(refresh.map((key) => client.invalidateQueries({ queryKey: [key] })))
      if (message) toast.success(message)
    },
    onError: (error) => toast.error(error.message),
  })
}

export function multipart(details: unknown, file?: File) {
  const data = new FormData()
  data.set("details", new Blob([JSON.stringify(details)], { type: "application/json" }))
  if (file?.size) data.set("file", file)
  return data
}

export function dateValue(form: FormData, key: string) {
  const value = String(form.get(key) ?? "")
  return value ? new Date(value).toISOString() : null
}
