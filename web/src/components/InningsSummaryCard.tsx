import type { InningsSummaryView } from "../types";

interface InningsSummaryCardProps {
  summaries: InningsSummaryView[];
}

export function InningsSummaryCard({ summaries }: InningsSummaryCardProps) {
  if (summaries.length === 0) return null;
  const latest = summaries[0];

  return (
    <section className="section-box" aria-label="Latest innings summary">
      <h2 className="section-head">
        <span>
          Innings summary · {latest.battingTeam} {latest.totalRuns}/{latest.wickets} ({latest.overs})
        </span>
        <span className="section-head-sub">
          C{latest.cycle} Inn {latest.innings}
          {latest.source === "ai" ? " · AI" : ""}
        </span>
      </h2>
      <div className="section-body">
        <ul className="summary-list">
          {latest.highlights.map((line, idx) => (
            <li key={idx}>{line}</li>
          ))}
        </ul>
      </div>
    </section>
  );
}
