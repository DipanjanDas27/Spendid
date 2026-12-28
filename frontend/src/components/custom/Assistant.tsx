import { useState } from 'react'
import { Sparkles } from 'lucide-react'
import {
  ask,
  type Task,
  type Reply,
  type Preview,
} from '../../services/assistant'
import './assistant.css'

type Props = { user: string; task: Task; apply?: (id: string) => void }

function Review({ destination, model, data }: Preview) {
  return (
    <>
      <strong>
        Review what goes to {destination} · {model}
      </strong>
      {'description' in data ? (
        <>
          <p>Description</p>
          <bdi>{data.description}</bdi>
          <p>Category names</p>
          <ul>
            {data.categories.map((name, i) => (
              <li key={i}>
                <bdi>{name}</bdi>
              </li>
            ))}
          </ul>
          <p>Check for personal details before sharing.</p>
        </>
      ) : (
        <>
          <table>
            <thead>
              <tr>
                <th>INR</th>
                <th>{data.previousMonth}</th>
                <th>{data.selectedMonth}</th>
              </tr>
            </thead>
            <tbody>
              {data.totalsINR.map((row) => (
                <tr key={row.metric}>
                  <th scope="row">{row.metric}</th>
                  <td>{row.previous}</td>
                  <td>{row.selected}</td>
                </tr>
              ))}
            </tbody>
          </table>
          <p>
            Only these totals will be shared. A month still in progress may look
            lower.
          </p>
        </>
      )}
    </>
  )
}

// Discard outstanding replies and approvals when the draft or owner changes.
export function Assistant(props: Props) {
  return (
    <RequestPanel key={JSON.stringify([props.user, props.task])} {...props} />
  )
}

function RequestPanel({ user, task, apply }: Props) {
  const [reply, setReply] = useState<Reply>()
  const [busy, setBusy] = useState(false)
  async function run(approved?: Preview) {
    setBusy(true)
    try {
      setReply(await ask(user, task, approved))
    } catch {
      setReply({
        message:
          approved?.destination === 'Ollama on this computer'
            ? 'Check that Ollama is running and the model is installed, then review a fresh preview.'
            : 'AI couldn’t finish. Review a fresh preview to try again.',
      })
    } finally {
      setBusy(false)
    }
  }
  const suggestion = reply?.suggestion
  return (
    <div className="assistant" aria-live="polite">
      {!reply && (
        <button
          type="button"
          className="link"
          disabled={busy}
          onClick={() => run()}
        >
          <Sparkles size={16} aria-hidden />
          {busy
            ? 'Preparing preview…'
            : 'month' in task
              ? 'Preview AI insight'
              : 'Preview AI category suggestion'}
        </button>
      )}
      {reply && (
        <>
          {reply.preview && <Review {...reply.preview} />}
          {reply.message && (
            <p>
              {'month' in task && <strong>{task.month} · </strong>}
              {reply.message}
            </p>
          )}
          {suggestion && (
            <p>
              AI suggests <strong>{suggestion.name}</strong>. You can still
              change it before saving.
            </p>
          )}
          <div className="assistant-actions">
            {reply.preview && (
              <button
                type="button"
                disabled={busy}
                onClick={() => run(reply.preview)}
              >
                {busy ? 'Waiting for AI…' : 'Send to AI'}
              </button>
            )}
            {suggestion && apply && (
              <button
                type="button"
                onClick={() => {
                  apply(suggestion.id)
                  setReply(undefined)
                }}
              >
                Use {suggestion.name}
              </button>
            )}
            <button
              type="button"
              className="link"
              disabled={busy}
              onClick={() => setReply(undefined)}
            >
              {reply.preview ? 'Cancel' : 'Dismiss'}
            </button>
          </div>
        </>
      )}
    </div>
  )
}
