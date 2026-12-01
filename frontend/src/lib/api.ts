// Gọi API backend. Mọi lỗi nghiệp vụ là ProblemDetail có `code` và `detail` (CLAUDE.md B3.5).

export class ApiError extends Error {
  status: number
  code: string
  constructor(status: number, code: string, message: string) {
    super(message)
    this.status = status
    this.code = code
  }
}

const TOKEN_KEY = 'cowork.token'

export const tokenStore = {
  get: () => localStorage.getItem(TOKEN_KEY),
  set: (token: string) => localStorage.setItem(TOKEN_KEY, token),
  clear: () => localStorage.removeItem(TOKEN_KEY),
}

let onUnauthorized: () => void = () => {}
export function setUnauthorizedHandler(handler: () => void) {
  onUnauthorized = handler
}

export type Query = Record<string, string | number | boolean | null | undefined | string[]>

export function queryString(query?: Query) {
  if (!query) return ''
  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(query)) {
    if (value === undefined || value === null || value === '') continue
    if (Array.isArray(value)) value.forEach((v) => params.append(key, v))
    else params.set(key, String(value))
  }
  const text = params.toString()
  return text ? `?${text}` : ''
}

interface Options {
  /** Dùng token khác token đang đăng nhập (khách vãng lai xem một đơn). */
  token?: string | null
}

async function request(method: string, path: string, body?: unknown, options: Options = {}): Promise<Response> {
  const headers: Record<string, string> = {}
  const token = options.token === undefined ? tokenStore.get() : options.token
  if (token) headers.Authorization = `Bearer ${token}`
  const isForm = body instanceof FormData
  if (body !== undefined && !isForm) headers['Content-Type'] = 'application/json'
  let response: Response
  try {
    response = await fetch(path, { method, headers, body: body === undefined ? undefined : isForm ? body : JSON.stringify(body) })
  } catch {
    throw new ApiError(0, 'NETWORK_ERROR', 'Không kết nối được máy chủ. Kiểm tra mạng rồi thử lại.')
  }
  if (response.ok) return response
  const problem = await response.json().catch(() => ({}))
  if (response.status === 401 && problem.code === 'UNAUTHORIZED' && token && token === tokenStore.get()) onUnauthorized()
  throw new ApiError(response.status, problem.code ?? 'ERROR', problem.detail ?? 'Có lỗi xảy ra, vui lòng thử lại.')
}

async function parse<T>(response: Response): Promise<T> {
  const text = await response.text()
  return (text ? JSON.parse(text) : null) as T
}

export const api = {
  get: async <T>(path: string, query?: Query, options?: Options) => parse<T>(await request('GET', path + queryString(query), undefined, options)),
  post: async <T>(path: string, body?: unknown, options?: Options) => parse<T>(await request('POST', path, body, options)),
  put: async <T>(path: string, body?: unknown, options?: Options) => parse<T>(await request('PUT', path, body, options)),
  del: async (path: string) => void (await request('DELETE', path)),
  blob: async (path: string, query?: Query) => (await request('GET', path + queryString(query))).blob(),
  /** Đọc luồng SSE bằng fetch vì EventSource không gửi được header Authorization. Trả về hàm dừng. */
  stream: (path: string, onEvent: (name: string) => void, onClose: () => void) => {
    const controller = new AbortController()
    const run = async () => {
      const response = await fetch(path, { headers: { Authorization: `Bearer ${tokenStore.get() ?? ''}` }, signal: controller.signal })
      if (!response.ok || !response.body) return
      const reader = response.body.getReader()
      const decoder = new TextDecoder()
      let buffer = ''
      for (;;) {
        const { done, value } = await reader.read()
        if (done) return
        buffer += decoder.decode(value, { stream: true })
        const lines = buffer.split('\n')
        buffer = lines.pop() ?? ''
        for (const line of lines) if (line.startsWith('event:')) onEvent(line.slice(6).trim())
      }
    }
    run().catch(() => {}).finally(() => { if (!controller.signal.aborted) onClose() })
    return () => controller.abort()
  },
}
