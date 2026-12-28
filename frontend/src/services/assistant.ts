import { request } from './auth'

export type Task = { kind: string; description: string } | { month: string }

type Figures = {
  previousMonth: string
  selectedMonth: string
  totalsINR: { metric: string; selected: string; previous: string }[]
}
export type Preview = {
  destination: string
  model: string
  data: Figures | { description: string; categories: string[] }
}
export type Reply = {
  preview?: Preview
  suggestion?: { id: string; name: string }
  message?: string
}

export function ask(user: string, task: Task, approved?: Preview) {
  const url = 'assistant/' + ('month' in task ? 'insights' : 'category')
  return request<Reply>(user, url, {
    url,
    method: 'post',
    body: approved ? { ...task, approved } : task,
    key: crypto.randomUUID(),
  })
}
