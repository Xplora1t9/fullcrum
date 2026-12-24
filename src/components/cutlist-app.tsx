import { useEffect, useMemo, useRef, useState } from "react";
import { Link } from "@tanstack/react-router";
import { Check, Search, UserMinus } from "lucide-react";
import { scanFollows, unfollowOne, type CutAccount, type CutResult, type ScanResult } from "@/lib/cutlist.functions";

const LIVE_CAP = 50;
const QUEUE_KEY = "unfollow-queue";
const TOKEN_KEY = "unfollow-token";

type SortKey = "quiet" | "loud" | "name";
type FilterKey = "all" | "small" | "lopsided";
type Mode = "practice" | "live";

type SavedQueue = {
  mode: Mode;
  you: ScanResult["you"];
  following: number;
  followers: number;
  note: string;
  truncated: boolean;
  pending: CutAccount[];
  done: number;
};

function initials(name: string) {
  const parts = name.trim().split(/\s+/).slice(0, 2);
  return parts.map((part) => part[0]?.toUpperCase() || "").join("") || "?";
}

function formatCount(n: number) {
  if (n >= 10000) return `${Math.round(n / 1000)}k`;
  return n.toLocaleString("en-US");
}

function formatWait(ms: number) {
  const total = Math.max(0, Math.ceil(ms / 1000));
  const minutes = Math.floor(total / 60);
  const seconds = total % 60;
  return `${minutes}:${String(seconds).padStart(2, "0")}`;
}

function readSaved(): SavedQueue | null {
  if (typeof localStorage === "undefined") return null;
  try {
    const raw = localStorage.getItem(QUEUE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as SavedQueue;
    if (!parsed?.pending?.length || !parsed.you?.id) return null;
    return parsed;
  } catch {
    return null;
  }
}

export function CutlistApp() {
  const [mode, setMode] = useState<Mode>("practice");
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
  const [keepGoing, setKeepGoing] = useState(true);
  const [waitUntil, setWaitUntil] = useState<number | null>(null);
  const [now, setNow] = useState(() => Date.now());
  const stopRef = useRef(false);
  const runRef = useRef(0);

  useEffect(() => {
    const saved = readSaved();
    if (!saved) return;
    setMode(saved.mode);
    setCutCount(saved.done);
    setScan({
      mode: saved.mode,
      you: saved.you,
      following: saved.following,
      followers: saved.followers,
      quiet: saved.pending,
      truncated: saved.truncated,
      note: saved.note,
    });
    try {
      const stored = sessionStorage.getItem(TOKEN_KEY) || "";
      if (stored) setToken(stored);
    } catch {
      /* tab storage can be blocked */
    }
  }, []);

  useEffect(() => {
    if (!waitUntil) return;
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, [waitUntil]);

  useEffect(() => {
    return () => {
      stopRef.current = true;
    };
  }, []);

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
  const waiting = waitUntil != null && waitUntil > now;

  function persist(nextPending: CutAccount[], done: number, source = scan) {
    if (!source) return;
    const payload: SavedQueue = {
      mode: source.mode,
      you: source.you,
      following: source.following,
      followers: source.followers,
      note: source.note,
      truncated: source.truncated,
      pending: nextPending,
      done,
    };
    try {
      if (nextPending.length) localStorage.setItem(QUEUE_KEY, JSON.stringify(payload));
      else localStorage.removeItem(QUEUE_KEY);
    } catch {
      /* ignore a full or blocked store */
    }
  }

  function switchMode(next: Mode) {
    if (busy) return;
    stopRef.current = true;
    setMode(next);
    setScan(null);
    setPicked({});
    setGone({});
    setQuery("");
    setError("");
    setConfirming(false);
    setWaitUntil(null);
    try {
      localStorage.removeItem(QUEUE_KEY);
    } catch {
      /* ignore */
    }
  }

  async function readList() {
    setError("");
    setBusy("scan");
    setGone({});
    setPicked({});
    setQuery("");
    setWaitUntil(null);
    stopRef.current = true;
    try {
      const result = await scanFollows({ data: { token: mode === "practice" ? "practice" : token } });
      setScan(result);
      setCutCount(0);
      persist(result.quiet, 0, result);
      if (mode === "live") {
        try {
          sessionStorage.setItem(TOKEN_KEY, token);
        } catch {
          /* ignore */
        }
      }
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

  function pause() {
    stopRef.current = true;
    setWaitUntil(null);
    setBusy(null);
  }

  async function runBatch(list: CutAccount[], source: ScanResult, alreadyDone: number) {
    const runId = runRef.current + 1;
    runRef.current = runId;
    stopRef.current = false;
    setConfirming(false);
    setBusy("cut");
    setError("");
    setWaitUntil(null);
    setProgress({ done: 0, total: list.length });
    let finished = 0;
    let windowUsed = 0;
    const pending = list.slice();
    try {
      while (pending.length && !stopRef.current && runRef.current === runId) {
        const account = pending[0];
        let result: CutResult;
        if (source.mode === "live") {
          result = await unfollowOne({
            data: { token, targetId: account.id, sourceId: source.you.id },
          });
        } else {
          await new Promise((resolve) => setTimeout(resolve, 40));
          result = { ok: true, remaining: null, resetAt: null };
        }
        if (stopRef.current || runRef.current !== runId) break;
        if (!result.ok) {
          const retryAt = result.retryAt && result.retryAt > Date.now() ? result.retryAt : Date.now() + 15 * 60 * 1000;
          if (result.retryAt || /paused|limit/i.test(result.message)) {
            setWaitUntil(retryAt);
            setError("X paused the queue. The rest stay listed.");
            persist(pending, alreadyDone + finished, source);
            if (keepGoing) {
              window.setTimeout(() => {
                if (!stopRef.current && runRef.current === runId) void runBatch(pending, source, alreadyDone + finished);
              }, Math.max(1000, retryAt - Date.now() + 1500));
            }
          } else {
            setError(result.message);
          }
          break;
        }
        pending.shift();
        finished += 1;
        windowUsed += 1;
        setGone((current) => ({ ...current, [account.id]: true }));
        setPicked((current) => ({ ...current, [account.id]: false }));
        setCutCount(alreadyDone + finished);
        setProgress({ done: finished, total: list.length });
        persist(pending, alreadyDone + finished, source);
        const hitCap = source.mode === "live" && (windowUsed >= LIVE_CAP || result.remaining === 0);
        if (hitCap && pending.length) {
          const retryAt = result.resetAt && result.resetAt > Date.now() ? result.resetAt : Date.now() + 15 * 60 * 1000;
          setWaitUntil(retryAt);
          persist(pending, alreadyDone + finished, source);
          if (keepGoing) {
            window.setTimeout(() => {
              if (!stopRef.current && runRef.current === runId) void runBatch(pending, source, alreadyDone + finished);
            }, Math.max(1000, retryAt - Date.now() + 1500));
          }
          break;
        }
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "Unfollow stopped.");
      persist(pending, alreadyDone + finished, source);
    } finally {
      if (runRef.current === runId) setBusy(null);
    }
  }

  function startCut() {
    if (!scan) return;
    const list = (selected.length ? selected : remaining).slice();
    if (!list.length) return;
    void runBatch(list, scan, cutCount);
  }

  const actionCount = selected.length || remaining.length;
  const actionLabel = selected.length ? `Unfollow ${selected.length} selected` : `Unfollow all ${remaining.length}`;

  return (
    <div className="cutlist">
      <header className="cut-top">
        <div>
          <p className="cut-kicker">X follows</p>
          <h1>Unfollow</h1>
        </div>
        <div className="cut-side">
          <p className="cut-count">{cutCount} unfollowed</p>
          <Link to="/monitor">Monitor</Link>
        </div>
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
              Used only to read your follows and unfollow. Kept in this tab, not on a server. X allows {LIVE_CAP} unfollows every 15 minutes. A long list keeps going on its own when you leave the tab open.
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
          <p className="cut-note">Sample accounts, so you can try a long unfollow. Your X account is not contacted.</p>
        )}
        <label className="cut-keep">
          <input type="checkbox" checked={keepGoing} onChange={(event) => setKeepGoing(event.target.checked)} />
          Keep going after each limit
        </label>
        <button type="button" className="primary" disabled={busy !== null || (mode === "live" && token.trim().length < 20)} onClick={readList}>
          {busy === "scan" ? "Reading follows…" : "Find who doesn't follow back"}
        </button>
        {error && busy !== "cut" ? <p className="cut-error">{error}</p> : null}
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
            {scan.truncated ? " The list stopped early because X pages out. Run it again later for the rest." : ""}
          </p>
          <div className="cut-tools">
            <label className="cut-search">
              <Search size={16} aria-hidden />
              <input value={query} onChange={(event) => setQuery(event.target.value)} placeholder="Search the list" />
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

      {scan && busy !== "cut" && actionCount > 0 && !waiting ? (
        <div className="cut-bar">
          <span>{selected.length ? `${selected.length} selected` : `${remaining.length} don't follow back`}</span>
          <button type="button" className="primary" onClick={() => setConfirming(true)}>
            <UserMinus size={16} aria-hidden />
            {selected.length ? "Unfollow" : "Unfollow all"}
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
          <button type="button" className="ghost" onClick={pause}>
            Pause
          </button>
        </div>
      ) : null}

      {waiting ? (
        <div className="cut-bar">
          <span className="cut-wait">Next batch in {formatWait((waitUntil || 0) - now)}</span>
          <button type="button" className="ghost" onClick={pause}>
            Stop
          </button>
        </div>
      ) : null}

      {confirming ? (
        <div className="cut-shade" role="presentation" onClick={() => setConfirming(false)}>
          <div className="cut-dialog" role="dialog" aria-modal="true" aria-labelledby="cut-title" onClick={(event) => event.stopPropagation()}>
            <h2 id="cut-title">{actionLabel}?</h2>
            <p>
              {mode === "live"
                ? `This removes your follow on X, ${LIVE_CAP} at a time. ${
                    keepGoing
                      ? "When X pauses, the rest stay queued and continue while this tab is open."
                      : "When X pauses, the rest stay queued until you continue."
                  } They are not notified by this app.`
                : "Practice only. These sample accounts leave the list. Your X account is not changed."}
            </p>
            {error ? <p className="cut-error">{error}</p> : null}
            <div className="cut-dialog-actions">
              <button type="button" className="ghost" onClick={() => setConfirming(false)}>
                Keep them
              </button>
              <button type="button" className="primary" onClick={startCut}>
                {actionLabel}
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
