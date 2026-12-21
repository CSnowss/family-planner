import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { del, patch, post, type Member, type Role, type UpdateMemberRequest } from '../api'

interface Props {
  member: Member
  isParent: boolean
  isSelf: boolean
}

export function MemberRow({ member, isParent, isSelf }: Props) {
  const qc = useQueryClient()
  const [editing, setEditing] = useState(false)
  const [resetting, setResetting] = useState(false)
  const [form, setForm] = useState({ name: member.name, email: member.email, role: member.role, color: member.color })
  const [password, setPassword] = useState('')

  const refresh = () => qc.invalidateQueries({ queryKey: ['family'] })
  const update = useMutation({
    mutationFn: () => {
      const body: UpdateMemberRequest = isParent ? form : { name: form.name, color: form.color }
      return patch<Member>(`/family/members/${member.id}`, body)
    },
    onSuccess: () => {
      setEditing(false)
      refresh()
      if (isSelf) qc.invalidateQueries({ queryKey: ['me'] })
    },
  })
  const reset = useMutation({
    mutationFn: () => post<void>(`/family/members/${member.id}/password`, { password }),
    onSuccess: () => {
      setResetting(false)
      setPassword('')
    },
  })
  const remove = useMutation({
    mutationFn: () => del(`/family/members/${member.id}`),
    onSuccess: refresh,
  })

  const onSave = (e: FormEvent) => {
    e.preventDefault()
    update.mutate()
  }
  const onReset = (e: FormEvent) => {
    e.preventDefault()
    reset.mutate()
  }
  const onRemove = () => {
    if (window.confirm(`Remove ${member.name} from the family?`)) remove.mutate()
  }
  const error = update.error ?? reset.error ?? remove.error

  return (
    <li>
      <span style={{ background: member.color, display: 'inline-block', width: 12, height: 12, borderRadius: 6 }} />{' '}
      {member.name} — {member.role.toLowerCase()}{' '}
      {(isParent || isSelf) && !editing && <button onClick={() => setEditing(true)}>Edit</button>}
      {isParent && <button onClick={() => setResetting(!resetting)}>Reset password</button>}
      {isParent && !isSelf && <button onClick={onRemove}>Remove</button>}
      {error && <p role="alert">{error.message}</p>}

      {editing && (
        <form onSubmit={onSave} style={{ display: 'grid', gap: 8, margin: '8px 0' }}>
          <input aria-label="Name" value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} required />
          {isParent && (
            <>
              <input aria-label="Email" type="email" value={form.email} onChange={(e) => setForm({ ...form, email: e.target.value })} required />
              <select aria-label="Role" value={form.role} onChange={(e) => setForm({ ...form, role: e.target.value as Role })}>
                <option value="CHILD">Child</option>
                <option value="PARENT">Parent</option>
              </select>
            </>
          )}
          <input aria-label="Color" type="color" value={form.color} onChange={(e) => setForm({ ...form, color: e.target.value })} />
          <div>
            <button disabled={update.isPending}>Save</button>{' '}
            <button type="button" onClick={() => setEditing(false)}>Cancel</button>
          </div>
        </form>
      )}

      {resetting && (
        <form onSubmit={onReset} style={{ display: 'grid', gap: 8, margin: '8px 0' }}>
          <input aria-label="New password" type="password" minLength={8} value={password} onChange={(e) => setPassword(e.target.value)} required />
          <button disabled={reset.isPending}>Set password</button>
        </form>
      )}
    </li>
  )
}
