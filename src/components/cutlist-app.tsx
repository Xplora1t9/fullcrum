import { useMemo, useState } from "react";
import { Check, Search, UserMinus } from "lucide-react";
import { scanFollows, unfollowOne, type CutAccount, type ScanResult } from "@/lib/cutlist.functions";

const LIVE_CAP = 50;

function initials(name: string) {
  const parts = name.trim().split(/\s+/).slice(0, 2);
  return parts.map((part) => part[0]?.toUpperCase() || "").join("") || "?";
}

function formatCount(n: number) {
  if (n >= 10000) return `${Math.round(n / 1000)}k`;
  return n.toLocaleString("en-US");
}

type SortKey = "quiet" | "loud" | "name";
type FilterKey = "all" | "small" | "lopsided";

export function CutlistApp() {
  const [mode, setMode] = useState<"practice" | "live">("practice");
  const [token, setToken] = useState("");
  const [showToken, setShowToken] = useState(false);
  const [scan, setScan] = useState<ScanResult | null>(null);
  const [busy, setBusy] = useState<"scan" | "cut" | null>(null);
  const [error, setError] = useState("");
  const [query, setQuery] = useState("");
  const [sort, setSort] = useState<SortKey>("quiet");
  const [filter, setFilter] = useState<FilterKey>("all");
  const [picked, setPicked] = useState<Record<string, boolean>>({});
  const [gone, setGone] = useState<Record<string, boolean>>({});
  const [confirming, setConfirming] = useState(false);
  const [progress, setProgress] = useState({ done: 0, total: 0 });
  const [cutCount, setCutCount] = useState(0);

  const remaining = useMemo(
    () => (scan?.quiet || []).filter((account) => !gone[account.id]),
    [scan, gone],
  );

  const visible = useMemo(() => {
    let list = remaining;
    if (filter === "small") list = list.filter((account) => account.followers < 100);
    if (filter === "lopsided") {
      list = list.filter((account) => account.following >= 200 && account.following >= account.followers * 5);
    }
    const q = query.trim().toLowerCase();
    if (q) {
      list = list.filter((account) => `${account.name} ${account.username} ${account.bio}`.toLowerCase().includes(q));
    }
    const sorted = list.slice();
    if (sort === "loud") sorted.sort((a, b) => b.followers - a.followers || a.username.localeCompare(b.username));
    else if (sort === "name") sorted.sort((a, b) => a.name.localeCompare(b.name) || a.username.localeCompare(b.username));
    else sorted.sort((a, b) => a.followers - b.followers || a.username.localeCompare(b.username));
    return sorted;
  }, [remaining, filter, query, sort]);

  const selected = visible.filter((account) => picked[account.id]);
  const batchSize = mode === "live" ? Math.min(selected.length, LIVE_CAP) : selected.length;

  function switchMode(next: "practice" | "live") {
    setMode(next);
    setScan(null);
    setPicked({});
    setGone({});
    setQuery("");
    setError("");
    setConfirming(false);
  }

  async function readList() {
    setError("");
    setBusy("scan");
    setGone({});
    setPicked({});
    setQuery("");
    try {
      const result = await scanFollows({ data: { token: mode === "practice" ? "practice" : token } });
      setScan(result);
    } catch (err) {
      setScan(null);
      setError(err instanceof Error ? err.message : "Could not read follows.");
    } finally {
      setBusy(null);
    }
  }

  function toggle(id: string) {
    setPicked((current) => ({ ...current, [id]: !current[id] }));
  }

  function selectAll() {
    const allOn = visible.length > 0 && visible.every((account) => picked[account.id]);
    setPicked((current) => {
      const next = { ...current };
      for (const account of visible) next[account.id] = !allOn;
      return next;
    });
  }

  async function cutSelected() {
    const batch = selected.slice(0, batchSize);
    setConfirming(false);
    setBusy("cut");
    setError("");
    setProgress({ done: 0, total: batch.length });
    let finished = 0;
    try {
      for (const account of batch) {
        if (mode === "live") {
          const result = await unfollowOne({
            data: { token, targetId: account.id, sourceId: scan?.you.id || "" },
          });
          if (!result.ok) {
            setError(result.message);
            break;
          }
          await new Promise((resolve) => setTimeout(resolve, 700));
        } else {
          await new Promise((resolve) => setTimeout(resolve, 140));
        }
        finished += 1;
        setGone((current) => ({ ...current, [account.id]: true }));
        setPicked((current) => ({ ...current, [account.id]: false }));
        setCutCount((count) => count + 1);
        setProgress({ done: finished, total: batch.length });
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "Unfollow stopped.");
    } finally {
      setBusy(null);
    }
  }

  return (
    <div className="cutlist">
      <header className="cut-top">
        <div>
          <p className="cut-kicker">X follows</p>
          <h1>Cutlist</h1>
        </div>
        <p className="cut-count">{cutCount} unfollowed this session</p>
      </header>

      <section className="cut-panel">
        <div className="cut-modes" role="tablist">
          <button type="button" role="tab" aria-selected={mode === "practice"} className={mode === "practice" ? "on" : ""} onClick={() => switchMode("practice")}>
            Practice list
          </button>
          <button type="button" role="tab" aria-selected={mode === "live"} className={mode === "live" ? "on" : ""} onClick={() => switchMode("live")}>
            My X account
          </button>
        </div>
        {mode === "live" ? (
          <div className="cut-token">
            <label htmlFor="token">User access token</label>
            <div className="cut-token-row">
              <input
                id="token"
                type={showToken ? "text" : "password"}
                autoComplete="off"
                spellCheck={false}
                placeholder="Paste a user token"
                value={token}
                onChange={(event) => setToken(event.target.value)}
              />
              <button type="button" className="ghost" onClick={() => setShowToken((value) => !value)}>
                {showToken ? "Hide" : "Show"}
              </button>
            </div>
            <p className="cut-note">
              Used only to read your follows and unfollow. It stays in this tab and is not saved. X allows 50 unfollows every 15 minutes.
            </p>
            <details className="cut-help">
              <summary>Where the token comes from</summary>
              <ol>
                <li>In the X developer portal, create an app with OAuth 2.0 user authentication.</li>
                <li>Allow the scopes users.read, follows.read, and follows.write.</li>
                <li>Generate a user access token and paste it here. An app-only key cannot unfollow.</li>
              </ol>
            </details>
          </div>
        ) : (
          <p className="cut-note">Sample accounts, so you can try the list and the unfollow step. Your X account is not contacted.</p>
        )}
        <button type="button" className="primary" disabled={busy !== null || (mode === "live" && token.trim().length < 20)} onClick={readList}>
          {busy === "scan" ? "Reading follows…" : "Find who doesn't follow back"}
        </button>
        {error ? <p className="cut-error">{error}</p> : null}
      </section>

      {scan ? (
        <>
          <section className="cut-stats">
            <div>
              <b>{formatCount(scan.following)}</b>
              <span>Following</span>
            </div>
            <div>
              <b>{formatCount(scan.followers)}</b>
              <span>Follow you</span>
            </div>
            <div>
              <b>{formatCount(remaining.length)}</b>
              <span>Don't follow back</span>
            </div>
          </section>
          <p className="cut-note cut-inline">
            @{scan.you.username}. {scan.note}
            {scan.truncated ? " The list stopped early because X pages out." : ""}
          </p>
          <div className="cut-tools">
            <label className="cut-search">
              <Search size={16} aria-hidden />
              <input value={query} onChange={(event) => setQuery(event.target.value)} placeholder="Search the quiet list" />
            </label>
            <button type="button" className="ghost" onClick={selectAll} disabled={!visible.length || busy === "cut"}>
              {visible.length > 0 && visible.every((account) => picked[account.id]) ? "Clear" : "Select all"}
            </button>
          </div>
          <div className="cut-filters">
            <label>
              Show
              <select value={filter} onChange={(event) => setFilter(event.target.value as FilterKey)}>
                <option value="all">Everyone who doesn't follow back</option>
                <option value="small">Under 100 followers</option>
                <option value="lopsided">Follows far more than followed</option>
              </select>
            </label>
            <label>
              Sort
              <select value={sort} onChange={(event) => setSort(event.target.value as SortKey)}>
                <option value="quiet">Fewest followers</option>
                <option value="loud">Most followers</option>
                <option value="name">Name</option>
              </select>
            </label>
          </div>
          <ul className="cut-list">
            {visible.length === 0 ? <li className="cut-empty">No one left on this list.</li> : null}
            {visible.map((account) => (
              <AccountRow key={account.id} account={account} on={!!picked[account.id]} onToggle={() => toggle(account.id)} />
            ))}
          </ul>
        </>
      ) : null}

      {selected.length > 0 && busy !== "cut" ? (
        <div className="cut-bar">
          <span>
            {selected.length} selected
            {mode === "live" && selected.length > LIVE_CAP ? ` · next ${LIVE_CAP}` : ""}
          </span>
          <button type="button" className="primary" onClick={() => setConfirming(true)}>
            <UserMinus size={16} aria-hidden />
            Unfollow
          </button>
        </div>
      ) : null}

      {busy === "cut" ? (
        <div className="cut-bar">
          <span>
            Unfollowing {progress.done} of {progress.total}
          </span>
          <div className="cut-meter" aria-hidden>
            <i style={{ width: `${progress.total ? (progress.done / progress.total) * 100 : 0}%` }} />
          </div>
        </div>
      ) : null}

      {confirming ? (
        <div className="cut-shade" role="presentation" onClick={() => setConfirming(false)}>
          <div className="cut-dialog" role="dialog" aria-modal="true" aria-labelledby="cut-title" onClick={(event) => event.stopPropagation()}>
            <h2 id="cut-title">Unfollow {batchSize}?</h2>
            <p>
              {mode === "live"
                ? selected.length > LIVE_CAP
                  ? `X allows ${LIVE_CAP} unfollows every 15 minutes. This removes the first ${LIVE_CAP}. The rest stay selected so you can continue later.`
                  : "This removes your follow on X. They are not notified by this app. You can follow them again later from X."
                : "Practice only. These sample accounts leave the list. Your X account is not changed."}
            </p>
            <div className="cut-dialog-actions">
              <button type="button" className="ghost" onClick={() => setConfirming(false)}>
                Keep them
              </button>
              <button type="button" className="primary" onClick={cutSelected}>
                Unfollow
              </button>
            </div>
          </div>
        </div>
      ) : null}
    </div>
  );
}

function AccountRow({ account, on, onToggle }: { account: CutAccount; on: boolean; onToggle: () => void }) {
  return (
    <li>
      <button type="button" className={on ? "cut-row on" : "cut-row"} onClick={onToggle} aria-pressed={on}>
        <span className="cut-avatar" aria-hidden>
          {initials(account.name)}
        </span>
        <span className="cut-who">
          <strong>{account.name}</strong>
          <em>@{account.username}</em>
          {account.bio ? <small>{account.bio}</small> : null}
          <small>
            {formatCount(account.followers)} followers · follows {formatCount(account.following)}
          </small>
        </span>
        <span className={on ? "cut-check on" : "cut-check"} aria-hidden>
          {on ? <Check size={14} /> : null}
        </span>
      </button>
    </li>
  );
}