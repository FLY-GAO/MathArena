export const subjects = { CALCULUS:'高等数学', LINEAR_ALGEBRA:'线性代数', PROBABILITY_STATS:'概率论与数理统计' }
export const exams = { MATH_1:'数学一', MATH_2:'数学二', MATH_3:'数学三' }
export const kinds = { SINGLE:'单选题', NUMERIC:'数值填空题', SUBJECTIVE:'解答题' }
export type Kind = keyof typeof kinds
export type Exam = keyof typeof exams
export type Subject = keyof typeof subjects
export interface Point { id:string; code:string; parentId?:string; title:string; enabled:boolean; subject:Subject }
export interface Paper {
  versionId:string; questionId?:string; kind:Kind; difficulty:number; stem:string; pointIds:string[]
  options:{id:string;text:string}[]
}
export interface Preview { questionId:string; current:Paper; favorite:boolean }
export interface Feedback { verdict:'CORRECT'|'WRONG'|'SELF_REVIEW'; expected:string; steps:string[]; explanation:string }
export interface Item { slot:number; question:Paper; myValue?:string; feedback?:Feedback }
export interface Snapshot { attemptId:string; state:string; items:Item[] }
export interface Page<T> { items:T[]; nextCursor?:string }
export interface Active { attemptId?:string; ticketId?:string; mode?:string; state:string }
