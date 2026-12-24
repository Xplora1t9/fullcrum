import { useEffect, useMemo, useRef, useState } from "react";
import { Play, RefreshCw } from "lucide-react";
import { LIVE_DESKS, streamNews, type Headline, type MonitorBoard, type StreamDesk } from "@/lib/monitor.functions";

type Page = "stories" | "map" | "heat" | "world" | "live";

const PLACES: [string, number, number, number][] = [
  ["Egypt", 26.8, 30.8, 18],
  ["Sudan", 15.5, 32.5, 74],
  ["South Sudan", 7.3, 30.2, 62],
  ["Ethiopia", 9, 40, 48],
  ["Yemen", 15.5, 48, 72],
  ["Saudi Arabia", 24, 45, 36],
  ["Iran", 32, 53, 64],
  ["Iraq", 33, 44, 58],
  ["Syria", 35, 38, 70],
  ["Israel", 31.4, 35.1, 66],
  ["Lebanon", 33.9, 35.8, 54],
  ["Ukraine", 49, 32, 82],
  ["Russia", 60, 90, 50],
  ["Pakistan", 30, 69, 58],
  ["Afghanistan", 33.9, 67.7, 60],
  ["India", 22, 79, 26],
  ["China", 35, 104, 30],
  ["Taiwan", 23.7, 121, 42],
  ["North Korea", 40, 127, 56],
  ["Myanmar", 21, 96, 64],
  ["Nigeria", 9.1, 8.7, 40],
  ["Congo", -2.5, 23.5, 58],
  ["Somalia", 6, 46, 62],
  ["Libya", 27, 17, 46],
  ["Turkey", 39, 35, 28],
  ["France", 46.2, 2.2, 14],
  ["United States", 39, -98, 22],
  ["Mexico", 23.6, -102, 34],
  ["United Kingdom", 54, -2, 12],
  ["Kenya", 0.2, 37.9, 24],
  ["Mali", 17, -2, 52],
];

function heatColor(score: number) {
  const t = Math.max(0, Math.min(100, score)) / 100;
  const r = Math.round(40 + t * 200);
  const g = Math.round(160 - t * 130);
  const b = Math.round(70 - t * 40);
  return `rgb(${r},${g},${b})`;
}

function when(value: string | number) {
  const time = typeof value === "number" ? value : Date.parse(value);
  if (!Number.isFinite(time) || time <= 0) return "";
  const mins = Math.round((Date.now() - time) / 60000);
  if (mins < 1) return "Just now";
  if (mins < 60) return `${mins}m ago`;
  if (mins < 1440) return `${Math.round(mins / 60)}h ago`;
  return `${Math.round(mins / 1440)}d ago`;
}

function embed(videoId: string) {
  const params = new URLSearchParams({
    autoplay: "1",
    mute: "1",
    playsinline: "1",
    rel: "0",
    modestbranding: "1",
  });
  return `https://www.youtube-nocookie.com/embed/${videoId}?${params.toString()}`;
}

const ALERT = /war|attack|earthquake|hurricane|ceasefire|election|killed|invasion|explosion|tsunami|coup|missile|strike/i;

export function WorldMonitor() {
  const [desks, setDesks] = useState<StreamDesk[]>(LIVE_DESKS);
  const [board, setBoard] = useState<MonitorBoard | null>(null);
  const [playing, setPlaying] = useState("");
  const [channel, setChannel] = useState(LIVE_DESKS[0]?.id || "cnn");
  const [page, setPage] = useState<Page>("stories");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [seen, setSeen] = useState("");
  const [pager, setPager] = useState(false);

  const active = desks.find((desk) => desk.id === channel) || desks[0];

  const alert = useMemo(() => {
    const rows = desks.flatMap((desk) => desk.headlines.map((story) => ({ ...story, desk: desk.name })));
    return rows.find((story) => story.link !== seen && ALERT.test(story.title)) || null;
  }, [desks, seen]);

  async function load(refresh = false) {
    setBusy(true);
    setError("");
    try {
      const next = await streamNews({ data: { refresh } });
      setBoard(next);
      setDesks(next.desks);
    } catch (err) {
      setError(err instanceof Error ? err.message : "The desks did not answer.");
    } finally {
      setBusy(false);
    }
  }

  useEffect(() => {
    try {
      setSeen(localStorage.getItem("elohim-pager-seen") || "");
      setPager(localStorage.getItem("elohim-pager") === "1");
    } catch {
      /* private mode still shows the pager on the page */
    }
    void load(false);
  }, []);

  useEffect(() => {
    if (!pager || !alert || typeof Notification === "undefined" || Notification.permission !== "granted") return;
    const key = "elohim-pager-sent";
    if (localStorage.getItem(key) === alert.link) return;
    localStorage.setItem(key, alert.link);
    try {
      new Notification("Elohim pager", { body: `${alert.desk}: ${alert.title}` });
    } catch {
      /* the on-page pager still shows the story */
    }
  }, [alert, pager]);

  function dismiss() {
    if (!alert) return;
    setSeen(alert.link);
    try {
      localStorage.setItem("elohim-pager-seen", alert.link);
    } catch {
      /* ignore */
    }
  }

  async function armPager() {
    if (typeof Notification === "undefined") return;
    const permission = await Notification.requestPermission();
    const on = permission === "granted";
    setPager(on);
    try {
      localStorage.setItem("elohim-pager", on ? "1" : "0");
    } catch {
      /* ignore */
    }
  }

  return (
    <main className="wm">
      <header className="wm-top">
        <div className="wm-brand">
          <p className="wm-kicker">Elohim 777</p>
          <h1>World Monitor</h1>
        </div>
        <div className="wm-actions">
          <p>{busy ? "Opening the desks" : "Stories first. Live picture stays small."}</p>
          <button type="button" className="wm-refresh" onClick={() => load(true)} disabled={busy}>
            <RefreshCw size={16} aria-hidden />
            Refresh
          </button>
        </div>
      </header>

      <nav className="wm-nav" aria-label="Monitor pages">
        {(
          [
            ["stories", "Stories"],
            ["map", "Map"],
            ["heat", "Heat"],
            ["world", "World"],
            ["live", "Live"],
          ] as const
        ).map(([id, label]) => (
          <button key={id} type="button" className={page === id ? "on" : ""} onClick={() => setPage(id)}>
            {label}
          </button>
        ))}
        <a href="/cutlist">Unfollow</a>
      </nav>

      {alert ? (
        <aside className="wm-pager">
          <div>
            <p className="wm-kicker">Pager · {alert.desk}</p>
            <strong>{alert.title}</strong>
          </div>
          <div className="wm-actions">
            <a href={alert.link} target="_blank" rel="noreferrer">
              Open
            </a>
            <button type="button" onClick={dismiss}>
              Seen
            </button>
            <button type="button" onClick={armPager}>
              {pager ? "Alerts on" : "Alert me"}
            </button>
          </div>
        </aside>
      ) : null}

      {error ? <p className="wm-error">{error}</p> : null}

      {page === "stories" ? (
        <section className="wm-cols" aria-label="Headlines">
          {desks.map((desk) => (
            <article key={desk.id} className="wm-desk">
              <h2>{desk.name}</h2>
              <StoryList desk={desk} busy={busy} />
            </article>
          ))}
        </section>
      ) : null}

      {page === "map" ? <SituationMap board={board} desks={desks} /> : null}

      {page === "heat" ? (
        <section className="wm-lower" aria-label="Instability">
          <article>
            <h2>Country heat</h2>
            <p className="wm-copy-note">A desk reading from headlines and the baseline of places already in the news. Not an official index.</p>
            <ul className="wm-rows">
              {scorePlaces(desks, board).map((place) => (
                <li key={place.name} className="wm-row">
                  <b style={{ color: heatColor(place.score) }}>{place.score}</b>
                  <span>{place.name}</span>
                </li>
              ))}
            </ul>
          </article>
        </section>
      ) : null}

      {page === "world" ? (
        <section className="wm-lower" aria-label="World">
          <article>
            <h2>Shaking ground</h2>
            <ul className="wm-rows">
              {(board?.pulse.quakes || []).length === 0 ? (
                <li className="wm-wait">{busy ? "Checking the last day of quakes." : "No recent quakes came through."}</li>
              ) : (
                board?.pulse.quakes.slice(0, 8).map((quake) => (
                  <li key={`${quake.time}-${quake.place}`} className="wm-row">
                    <b>{quake.mag.toFixed(1)}</b>
                    <span>{quake.place}</span>
                    <em>{when(quake.time)}</em>
                  </li>
                ))
              )}
            </ul>
          </article>
          <article>
            <h2>Air right now</h2>
            <ul className="wm-cities">
              {(board?.pulse.cities || []).length === 0 ? (
                <li className="wm-wait">{busy ? "Reading city temperatures." : "City readings did not arrive."}</li>
              ) : (
                board?.pulse.cities.map((city) => (
                  <li key={city.name}>
                    <span>{city.name}</span>
                    <b>{Math.round(city.temp)}°</b>
                  </li>
                ))
              )}
            </ul>
          </article>
        </section>
      ) : null}

      {page === "live" ? (
        <section className="wm-live" aria-label="Live news">
          <div className="wm-nav">
            {desks.map((desk) => (
              <button key={desk.id} type="button" className={desk.id === channel ? "on" : ""} onClick={() => { setChannel(desk.id); setPlaying(""); }}>
                {desk.name}
              </button>
            ))}
          </div>
          <div className="wm-screen">
            {playing ? (
              <iframe title={`${active.name} live`} src={embed(playing)} allow="autoplay; encrypted-media; picture-in-picture" allowFullScreen />
            ) : (
              <div className="wm-open">
                <div>
                  <p className="wm-kicker">{active.name}</p>
                  <strong>Live desk</strong>
                </div>
                <button type="button" className="wm-play" onClick={() => setPlaying(active.videoId)}>
                  <Play size={16} aria-hidden />
                  Play
                </button>
              </div>
            )}
          </div>
          <p className="wm-copy-note">The picture stays in this column. Stories have their own page.</p>
          <StoryList desk={active} busy={busy} />
        </section>
      ) : null}
    </main>
  );
}

function scorePlaces(desks: StreamDesk[], board: MonitorBoard | null) {
  const blob = desks.flatMap((desk) => desk.headlines.map((story) => story.title)).join(" \n ");
  return PLACES.map(([name, lat, lon, base]) => {
    const mentions = (blob.match(new RegExp(name, "ig")) || []).length;
    const near = (board?.pulse.quakes || []).some((quake) => Math.abs(quake.lat - lat) < 8 && Math.abs(quake.lon - lon) < 8);
    const score = Math.min(100, base + mentions * 4 + (near ? 6 : 0));
    return { name, lat, lon, score };
  }).sort((a, b) => b.score - a.score);
}

function SituationMap({ board, desks }: { board: MonitorBoard | null; desks: StreamDesk[] }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  useEffect(() => {
    const node = canvas.current;
    if (!node) return;
    const places = scorePlaces(desks, board);
    const draw = () => {
      const width = node.clientWidth;
      const height = node.clientHeight;
      const ratio = window.devicePixelRatio || 1;
      node.width = Math.floor(width * ratio);
      node.height = Math.floor(height * ratio);
      const ctx = node.getContext("2d");
      if (!ctx) return;
      ctx.setTransform(ratio, 0, 0, ratio, 0, 0);
      ctx.fillStyle = "#07111f";
      ctx.fillRect(0, 0, width, height);
      ctx.strokeStyle = "rgba(228,197,109,0.12)";
      ctx.lineWidth = 1;
      for (let lon = -180; lon <= 180; lon += 30) {
        const x = ((lon + 180) / 360) * width;
        ctx.beginPath();
        ctx.moveTo(x, 0);
        ctx.lineTo(x, height);
        ctx.stroke();
      }
      for (let lat = -60; lat <= 80; lat += 30) {
        const y = ((90 - lat) / 180) * height;
        ctx.beginPath();
        ctx.moveTo(0, y);
        ctx.lineTo(width, y);
        ctx.stroke();
      }
      for (const place of places) {
        const x = ((place.lon + 180) / 360) * width;
        const y = ((90 - place.lat) / 180) * height;
        const radius = 8 + place.score / 12;
        ctx.beginPath();
        ctx.fillStyle = heatColor(place.score);
        ctx.globalAlpha = 0.85;
        ctx.arc(x, y, radius, 0, Math.PI * 2);
        ctx.fill();
        if (place.score >= 50) {
          ctx.globalAlpha = 1;
          ctx.fillStyle = "#f4efe2";
          ctx.font = "12px Outfit, sans-serif";
          ctx.fillText(place.name, x + radius + 4, y + 4);
        }
      }
      ctx.globalAlpha = 1;
      for (const quake of board?.pulse.quakes || []) {
        if (!quake.lat && !quake.lon) continue;
        const x = ((quake.lon + 180) / 360) * width;
        const y = ((90 - quake.lat) / 180) * height;
        ctx.beginPath();
        ctx.strokeStyle = "#7dd3e0";
        ctx.lineWidth = 2;
        ctx.arc(x, y, 6 + quake.mag, 0, Math.PI * 2);
        ctx.stroke();
      }
    };
    draw();
    const observer = new ResizeObserver(draw);
    observer.observe(node);
    return () => observer.disconnect();
  }, [board, desks]);
  return (
    <section className="wm-map-wrap" aria-label="Situation map">
      <canvas ref={canvas} className="wm-map" />
      <p className="wm-copy-note">Green is quieter. Red is hotter. Rings are quakes from the last day. This map draws itself, so it does not wait on street tiles.</p>
    </section>
  );
}

function StoryList({ desk, busy }: { desk: StreamDesk; busy: boolean }) {
  return (
    <ul className="wm-list">
      {desk.headlines.length === 0 ? (
        <li className="wm-wait">{busy ? "Reading the latest stories." : "No stories from this desk yet."}</li>
      ) : (
        desk.headlines.map((story: Headline) => (
          <li key={story.link}>
            <a className="wm-story" href={story.link} target="_blank" rel="noreferrer">
              <span>{when(story.date) || desk.name}</span>
              <b>{story.title}</b>
            </a>
          </li>
        ))
      )}
    </ul>
  );
}
