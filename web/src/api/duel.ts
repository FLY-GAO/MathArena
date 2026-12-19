import type { Item,Exam } from './bank'
export interface Rule {exam:Exam; syllabusYear:number; count:number; pointId?:string}
export interface Ticket {ticketId:string;state:string;attemptId?:string;elo:number;window:number;expiresAt:string;revision:number}
export interface Room {
  attemptId:string; mode:'FRIEND'|'RANKED'; state:string; revision:number; exam:Exam
  serverTime:string; deadlineAt:string; itemCount:number; items?:Item[]
  me:{ready:boolean;finished:boolean;acceptedSlots:number[]}
  opponent?:{nickname:string;ready:boolean;finished:boolean;answered:number}
}
export interface Score {nickname:string;correct:number;elapsedMs:number;result:'WIN'|'LOSS'|'DRAW';delta?:number}
export interface Result {me:Score;opponent:Score;reviews:Item[];projectionState:string}
export interface Recent {attemptId:string;mode:string;exam:Exam;result:Score['result'];closedAt:string}
export const labels={WIN:'胜利',LOSS:'落败',DRAW:'平局'}
export const time=(ms:number)=>Math.floor(ms/60000)+':'+String(Math.floor(ms/1000)%60).padStart(2,'0')
