import { useEffect, useState } from 'react'
import { CREW, latestStep, type Member, moodOf, shorten } from './team'
import type { AgentStep } from './types'

const BOARD_SPOT = 460

/** An office driven by the real agent events. Click a teammate to put their work on the board. */
export default function Office({ steps, busy }: { steps: AgentStep[]; busy: boolean }) {
  const [picked, setPicked] = useState<string | null>(null)
  const [now, setNow] = useState(() => new Date())
  const last = steps.at(-1)

  // New activity takes the board back from whoever was clicked.
  useEffect(() => setPicked(null), [steps.length, last?.status])
  useEffect(() => {
    const timer = setInterval(() => setNow(new Date()), 30000)
    return () => clearInterval(timer)
  }, [])

  const shown = picked ?? last?.agent ?? null
  const member = CREW.find((m) => m.role === shown)
  const step = shown ? latestStep(steps, shown) : undefined
  const minute = now.getMinutes() * 6
  const hour = (now.getHours() % 12) * 30 + now.getMinutes() / 2

  return (
    <svg className="office" viewBox="0 0 1000 340" preserveAspectRatio="xMidYMax meet" role="group" aria-label="Your agent team">
      <rect width="1000" height="250" fill="#1c1b22" />
      <rect y="250" width="1000" height="90" fill="#3a2a20" />
      {[268, 290, 316].map((y) => <line key={y} x1="0" x2="1000" y1={y} y2={y} stroke="#2b1f18" />)}

      {/* night window */}
      <g>
        <rect x="620" y="28" width="250" height="150" rx="4" fill="#111a33" stroke="#4b4a57" strokeWidth="5" />
        {[[632, 90], [668, 66], [712, 108], [750, 80], [796, 98], [832, 70]].map(([x, y]) => (
          <g key={x}>
            <rect x={x} y={y} width="30" height={176 - y} fill="#232f52" />
            {[0, 1, 2, 3].map((r) => <rect key={r} x={x + 6 + (r % 2) * 12} y={y + 8 + r * 15} width="6" height="6" fill="#fde68a" opacity=".8" />)}
          </g>
        ))}
        <circle cx="845" cy="50" r="10" fill="#fef9c3" />
        <line x1="745" x2="745" y1="28" y2="178" stroke="#4b4a57" strokeWidth="4" />
      </g>

      {/* clock */}
      <g transform="translate(62 62)">
        <circle r="28" fill="#f5f5f4" stroke="#8a5a3b" strokeWidth="5" />
        <line y2="-14" stroke="#111" strokeWidth="3" transform={`rotate(${hour})`} />
        <line y2="-21" stroke="#111" strokeWidth="2" transform={`rotate(${minute})`} />
        <circle r="2.5" fill="#dc2626" />
      </g>

      {/* plant and lamp */}
      <path d="M40 250 q-22 -50 -8 -70 q14 24 8 50 q0 -40 18 -52 q8 30 -14 62 q16 -24 32 -24 q-8 24 -30 34z" fill="#3f8f5a" />
      <rect x="28" y="244" width="30" height="24" rx="4" fill="#d6d3d1" />
      <path d="M958 150 h26 l8 24 h-42z" fill="#fcd34d" />
      <line x1="971" x2="971" y1="174" y2="262" stroke="#a8a29e" strokeWidth="3" />
      <ellipse cx="971" cy="175" rx="46" ry="26" fill="#fcd34d" opacity=".08" />

      {/* whiteboard */}
      <rect x="230" y="18" width="350" height="170" rx="8" fill="#f8fafc" stroke="#94a3b8" strokeWidth="4" />
      <rect x="340" y="188" width="26" height="6" fill="#38bdf8" />
      <rect x="372" y="188" width="26" height="6" fill="#ec4899" />
      <foreignObject x="242" y="28" width="326" height="150">
        <div className="board" aria-live="polite">
          {member && step ? (
            <>
              <b>{member.name} · {member.role}</b>
              <p>{step.status === 'working' ? `${step.summary}…` : step.summary}</p>
              <ul>{step.notes.map((note, i) => <li key={i}>{note}</li>)}</ul>
            </>
          ) : (
            <>
              <b>{member ? `${member.name} · ${member.role}` : 'TEAM BOARD'}</b>
              <p>{member ? 'Waiting for their turn.' : busy ? 'Getting started…' : 'Each of us works on one stage and waits for your approval. Click anyone to see their notes.'}</p>
            </>
          )}
        </div>
      </foreignObject>

      {/* desks */}
      {CREW.slice(1).map((m) => (
        <g key={m.role}>
          <rect x={m.desk - 62} y="262" width="124" height="10" rx="3" fill="#8a5a3b" />
          <rect x={m.desk - 54} y="272" width="7" height="40" fill="#5c3b27" />
          <rect x={m.desk + 47} y="272" width="7" height="40" fill="#5c3b27" />
          <rect x={m.desk + 14} y="240" width="36" height="23" rx="3" fill="#64748b" />
          <circle cx={m.desk + 32} cy="251" r="3" fill={m.color} />
        </g>
      ))}

      {CREW.map((m) => (
        <Teammate
          key={m.role}
          member={m}
          mood={moodOf(steps, m.role)}
          selected={shown === m.role}
          speech={last?.agent === m.role && last.status === 'done' ? last.summary : ''}
          onPick={() => setPicked(m.role)}
        />
      ))}
    </svg>
  )
}

interface TeammateProps {
  member: Member
  mood: ReturnType<typeof moodOf>
  selected: boolean
  speech: string
  onPick: () => void
}

function Teammate({ member, mood, selected, speech, onPick }: TeammateProps) {
  const { name, short, color, skin, desk, role } = member
  const x = mood === 'working' ? BOARD_SPOT : desk
  const y = mood === 'working' ? 252 : 238
  const [walking, setWalking] = useState(false)

  useEffect(() => {
    setWalking(true)
    const timer = setTimeout(() => setWalking(false), 900)
    return () => clearTimeout(timer)
  }, [x])

  const status = walking && mood === 'working' ? 'coming over' : mood === 'working' ? 'thinking' : mood === 'done' ? 'done ✓' : 'at desk'

  return (
    <g
      className="mate"
      style={{ transform: `translate(${x}px, ${y}px)` }}
      role="button"
      tabIndex={0}
      aria-label={`${name}, ${role}, ${status}`}
      aria-pressed={selected}
      onClick={onPick}
      onKeyDown={(e) => {
        if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); onPick() }
      }}
    >
      <g className={walking ? 'walking' : mood === 'working' ? 'thinking' : 'breathing'}>
        <ellipse cy="58" rx="30" ry="6" fill="#000" opacity=".3" />
        {selected && <ellipse cy="58" rx="36" ry="9" fill="none" stroke={color} strokeWidth="2" />}
        <rect x="-14" y="42" width="10" height="16" rx="4" fill={skin} />
        <rect x="4" y="42" width="10" height="16" rx="4" fill={skin} />
        <rect x="-19" y="6" width="38" height="42" rx="16" fill={color} />
        {/* antennae */}
        <path d="M-13 -44 q-6 -14 -15 -16 M13 -44 q6 -14 15 -16" fill="none" stroke={skin} strokeWidth="3.5" strokeLinecap="round" />
        <circle cx="-28" cy="-60" r="4.5" fill={color} />
        <circle cx="28" cy="-60" r="4.5" fill={color} />
        {/* wide head with a narrow chin */}
        <path d="M0 -49 C20 -49 32 -38 31 -23 C30 -6 12 9 0 9 C-12 9 -30 -6 -31 -23 C-32 -38 -20 -49 0 -49Z" fill={skin} />
        <g className="eye">
          <ellipse cx="-11" cy="-21" rx="9" ry="5.5" transform="rotate(24 -11 -21)" fill="#0b1020" />
          <ellipse cx="11" cy="-21" rx="9" ry="5.5" transform="rotate(-24 11 -21)" fill="#0b1020" />
          <circle cx="-13" cy="-23" r="1.8" fill="#fff" />
          <circle cx="9" cy="-23" r="1.8" fill="#fff" />
        </g>
        <path d="M-5 -3 q5 4 10 0" fill="none" stroke="#0b1020" strokeWidth="1.8" strokeLinecap="round" />
        {short === 'PM' && <path d="M-4 8 h8 l3 22 l-7 7 l-7 -7z" fill="#7c2d12" />}
        {short === 'Design' && <><ellipse cx="-4" cy="-45" rx="22" ry="8" fill="#be185d" /><circle cx="-4" cy="-53" r="3" fill="#be185d" /></>}
        {short === 'Dev' && <><path d="M-32 -22 a32 32 0 0 1 64 0" fill="none" stroke="#0ea5e9" strokeWidth="5" /><rect x="-36" y="-30" width="9" height="18" rx="4" fill="#0ea5e9" /><rect x="27" y="-28" width="9" height="18" rx="4" fill="#0ea5e9" /></>}
        {short === 'QA' && <><circle cx="11" cy="-21" r="11" fill="none" stroke="#365314" strokeWidth="3" /><line x1="19" y1="-13" x2="28" y2="6" stroke="#365314" strokeWidth="3" /></>}
      </g>
      <rect x="-44" y="64" width="88" height="19" rx="9.5" fill="#0f172a" stroke={color} />
      <text y="77" textAnchor="middle" fill="#f8fafc" fontSize="11" fontWeight="700">{name} · {short}</text>
      <text y="96" textAnchor="middle" fill="#d6d3d1" fontSize="10" fontStyle="italic">{status}</text>
      {speech && (
        <foreignObject x="-80" y="-128" width="160" height="62" pointerEvents="none">
          <div className="bubble-wrap"><div className="bubble" style={{ borderColor: color }}>{shorten(speech, 60)}</div></div>
        </foreignObject>
      )}
    </g>
  )
}
