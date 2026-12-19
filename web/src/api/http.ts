export interface Goal {
  exam: 'MATH_1' | 'MATH_2' | 'MATH_3'
  targetScore: number
  dailyCount: number
  examDay: string
}
export interface Me {
  id: string
  nickname: string
  role: 'STUDENT' | 'ADMIN'
  streak: number
  checkedToday: boolean
  goal?: Goal
}
export interface Token { accessToken: string; expiresIn: number; role: Me['role'] }
export class ApiError extends Error {
  constructor(public status: number, public code: string, message: string) { super(message) }
}

export async function request<T>(path: string, method = 'GET', data?: unknown, access?: string, key?: string): Promise<T> {
  const headers = new Headers()
  if (key) headers.set('Idempotency-Key', key)
  if (access) headers.set('Authorization', 'Bearer ' + access)
  if (data !== undefined) headers.set('Content-Type', 'application/json')
  let response: Response
  try {
    response = await fetch('/api/v1' + path, {
      method, headers, credentials: 'same-origin', body: JSON.stringify(data),
      signal: AbortSignal.timeout(12000)
    })
  } catch {
    throw new Error('网络连接失败，请检查连接后重试')
  }
  const result = await response.json().catch(() => null)
  if (!response.ok || result?.code !== 'OK') {
    throw new ApiError(response.status, result?.code, result?.message || '服务暂不可用，请稍后再试')
  }
  return result.data
}
