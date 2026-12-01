import { useEffect } from 'react'

interface RulesDrawerProps {
  onClose: () => void
}

/**
 * A short, in-product explanation of the rules the engine and the validator share.
 *
 * The same facts are in the README, but a manager should not have to leave the roster to
 * find out why a day is blocked or why a gap can still be published.
 */
export function RulesDrawer({ onClose }: RulesDrawerProps) {
  useEffect(() => {
    function onKey(event: KeyboardEvent) {
      if (event.key === 'Escape') {
        onClose()
      }
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onClose])

  return (
    <div className="drawer-backdrop" role="presentation" onClick={onClose}>
      <aside
        className="drawer"
        role="dialog"
        aria-modal="true"
        aria-labelledby="rules-title"
        onClick={(event) => event.stopPropagation()}
      >
        <header className="drawer-head">
          <div>
            <h2 id="rules-title">How the roster is built</h2>
            <p>The rules the engine and the validator share.</p>
          </div>
          <button type="button" className="icon-button" onClick={onClose} aria-label="Close rules">
            ×
          </button>
        </header>
        <div className="drawer-body">
          <section className="rule-card">
            <span className="rule-tag info">Coverage</span>
            <h3>One brand-day at a time</h3>
            <p>
              Working a brand credits every open process of that brand the person is assigned
              to. The footer counts required and covered slots per day, so a brand with three
              processes is not credited three times for one person.
            </p>
          </section>

          <section className="rule-card">
            <span className="rule-tag hard">Hard rule</span>
            <h3>Rest is not negotiable</h3>
            <p>
              Nobody works more than six consecutive days. Off placement, local search and the
              validator all enforce the same limit, so a manual edit cannot slip past it.
            </p>
          </section>

          <section className="rule-card">
            <span className="rule-tag soft">Policy</span>
            <h3>Weekly offs follow the policy</h3>
            <p>
              A rolling-7 policy gets floor(schedulable days / 7) × offs per week. A day the
              client calendar is closed is <em>not scheduled</em>, not a weekly off, so it does
              not consume the person's off allowance.
            </p>
          </section>

          <section className="rule-card">
            <span className="rule-tag hard">Capacity</span>
            <h3>Only approved leave reduces capacity</h3>
            <p>
              Pending leave is visible on the Leave page but does not move the roster. Approving
              a request changes capacity and the API tells you whether an existing roster should
              be regenerated.
            </p>
          </section>

          <section className="rule-card">
            <span className="rule-tag soft">Publishing</span>
            <h3>Gaps can be accepted; broken rules cannot</h3>
            <p>
              A leave clash, a double-booking or a missing assignment always blocks publishing.
              A coverage shortfall can be published with an explicit acknowledgement, and the
              decision is written to the audit log.
            </p>
          </section>

          <section className="rule-card">
            <span className="rule-tag info">Editing</span>
            <h3>Leave and unavailability have their own workflow</h3>
            <p>
              Managers can mark a day working or a weekly off here. Leave comes from an approved
              request and unavailability from an availability block, so neither can be typed
              straight into a cell.
            </p>
          </section>

          <section className="rule-card">
            <span className="rule-tag info">Legend</span>
            <h3>Reading a cell</h3>
            <p>
              W working · OFF weekly off · LV approved leave · PH public holiday · BLK
              unavailable · CO comp-off · · client calendar closed. The footer repeats the
              required, covered and deficit counts for the days on screen.
            </p>
          </section>
        </div>
      </aside>
    </div>
  )
}
