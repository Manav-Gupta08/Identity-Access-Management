import { create } from 'zustand'

export interface Toast {
  id: number
  tone: 'success' | 'error'
  message: string
}

interface ToastState {
  toasts: Toast[]
  show: (tone: Toast['tone'], message: string) => void
  dismiss: (id: number) => void
}

let nextId = 1

export const useToasts = create<ToastState>((set) => ({
  toasts: [],
  show: (tone, message) =>
    set((state) => ({ toasts: [...state.toasts.slice(-3), { id: nextId++, tone, message }] })),
  dismiss: (id) => set((state) => ({ toasts: state.toasts.filter((toast) => toast.id !== id) })),
}))

export const toast = {
  success: (message: string) => useToasts.getState().show('success', message),
  error: (message: string) => useToasts.getState().show('error', message),
}
