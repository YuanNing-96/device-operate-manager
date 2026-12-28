import { api, type CapabilityConsent, type CapabilityOperation } from './api'

export type RealtimeEvent =
  | {
      type: 'snapshot'
      operations: CapabilityOperation[]
      consents: CapabilityConsent[]
      pendingCount: number
      serverTime?: string
    }
  | { type: 'operation'; operation: CapabilityOperation; pendingCount: number }
  | { type: 'consent'; consent: CapabilityConsent; pendingCount: number }
  | { type: 'ping'; pendingCount: number; serverTime?: string }

type Listener = (event: RealtimeEvent) => void

class RealtimeClient {
  private socket: WebSocket | null = null
  private started = false
  private generation = 0
  private retryTimer: number | undefined
  private readonly listeners = new Set<Listener>()

  onEvent(listener: Listener): () => void {
    this.listeners.add(listener)
    return () => this.listeners.delete(listener)
  }

  start(): void {
    if (this.started) return
    this.started = true
    void this.connect()
  }

  stop(): void {
    this.started = false
    this.generation += 1
    if (this.retryTimer !== undefined) {
      window.clearTimeout(this.retryTimer)
      this.retryTimer = undefined
    }
    const socket = this.socket
    this.socket = null
    if (socket) {
      socket.onclose = null
      socket.onerror = null
      socket.onmessage = null
      socket.close()
    }
  }

  private async connect(): Promise<void> {
    const generation = ++this.generation
    try {
      const ticket = await api.createRealtimeTicket()
      if (!this.started || generation !== this.generation) return
      const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:'
      const path = ticket.path.startsWith('/') ? ticket.path : `/${ticket.path}`
      const url = `${protocol}//${window.location.host}${path}?ticket=${encodeURIComponent(ticket.ticket)}`
      const socket = new WebSocket(url)
      this.socket = socket
      socket.onmessage = (message) => this.receive(message.data)
      socket.onerror = () => socket.close()
      socket.onclose = () => {
        if (this.socket === socket) {
          this.socket = null
        }
        this.scheduleReconnect(generation)
      }
    } catch {
      this.scheduleReconnect(generation)
    }
  }

  private scheduleReconnect(generation: number): void {
    if (!this.started || generation !== this.generation || this.retryTimer !== undefined) return
    this.retryTimer = window.setTimeout(() => {
      this.retryTimer = undefined
      if (this.started && generation === this.generation) {
        void this.connect()
      }
    }, 2000)
  }

  private receive(raw: string): void {
    let event: RealtimeEvent
    try {
      event = JSON.parse(raw) as RealtimeEvent
    } catch {
      return
    }
    if (!event || typeof event.type !== 'string') return
    if (event.type === 'ping' && this.socket?.readyState === WebSocket.OPEN) {
      this.socket.send(JSON.stringify({ type: 'pong' }))
    }
    for (const listener of this.listeners) {
      try {
        listener(event)
      } catch (error) {
        console.error('realtime listener failed', error)
      }
    }
  }
}

export const realtime = new RealtimeClient()
