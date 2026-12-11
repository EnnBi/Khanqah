/**
 * Audio Relay Server
 *
 * Accepts WebSocket connections from the admin "Go Live" screen,
 * receives binary audio chunks (WebM/Opus from MediaRecorder on web,
 * or raw PCM from expo-av on native), and pipes them through ffmpeg
 * into the local Nginx-RTMP server.
 *
 * Optional recording: pass ?record=true&session_id=X&category_id=Y in the
 * WebSocket URL. The relay records a parallel MP3 and POSTs to the backend
 * finalize endpoint when the broadcast ends.
 *
 * Usage:  node audio-relay.js
 * Listens on port 3001 (WebSocket).
 */

const WebSocket = require('ws');
const { spawn, execSync, spawnSync } = require("child_process");
const http = require("http");
const url = require("url");
const fs = require("fs");
const path = require("path");

// Ensure HLS and recordings output directories exist
try { execSync("mkdir -p /tmp/hls /tmp/khanqah-recordings"); } catch (_) {}

const PORT = 3001;
const HLS_DIR = "/tmp/hls";
const HLS_URL = "/tmp/hls/stream.m3u8";
const BACKEND_FINALIZE = "http://127.0.0.1:8090/api/internal/finalize-recording";
const INTERNAL_SECRET = process.env.INTERNAL_SECRET || "";

// How often to ping clients so we can detect dead connections
const PING_MS = 15_000;
// If a client hasn't sent data within this window, tear it down
const IDLE_MS = 45_000;

const ALLOWED_SAMPLE_RATES = [8000, 16000, 22050, 44100, 48000];

const wss = new WebSocket.Server({ port: PORT });

// Only allow one active stream at a time
let activeStream = null;

// The live session whose audio is currently in HLS_DIR. ffmpeg leaves the last playlist and
// segments behind when a broadcast ends, so the next broadcast must not inherit them: listeners
// who join would first hear the end of the previous one. The same session reconnecting after a
// dropped connection, though, carries on from where it was.
let lastHlsSession = null;

/** Clears leftovers of an earlier broadcast; returns true when this one continues the last. */
function prepareHls(sessionId) {
  const continuing = !!sessionId && sessionId === lastHlsSession;
  if (!continuing) {
    try {
      for (const name of fs.readdirSync(HLS_DIR)) {
        if (/^stream.*\.(ts|m3u8)$/.test(name)) fs.unlinkSync(path.join(HLS_DIR, name));
      }
    } catch (err) {
      console.error('[relay] Could not clear old HLS files:', err.message);
    }
  }
  lastHlsSession = sessionId || null;
  return continuing;
}

wss.on('connection', (ws, req) => {
  const clientIp = req.socket.remoteAddress;
  console.log(`[relay] Client connected from ${clientIp}`);

  if (activeStream) {
    console.log('[relay] Rejected connection — another stream is already active');
    ws.close(4001, 'Another stream is already active');
    return;
  }

  // Parse recording params from URL query string
  const query = url.parse(req.url, true).query;
  const shouldRecord = query.record === 'true';
  const sessionId    = (query.session_id || '').replace(/[^a-zA-Z0-9\-]/g, '');
  const categoryId   = (query.category_id || '').replace(/[^a-zA-Z0-9\-]/g, '');
  const recordingPath = shouldRecord && sessionId
    ? `/tmp/khanqah-recordings/${sessionId}.mp3`
    : null;

  if (shouldRecord) {
    console.log(`[relay] Recording enabled → ${recordingPath}`);
  }

  let ffmpegHls       = null;
  let ffmpegRecording = null;
  let inputFormat     = null;
  let configured      = false;
  let lastDataAt      = Date.now();
  let pongReceived    = true;
  let pingInterval    = null;
  let idleInterval    = null;
  let streamStartedAt = null;

  function startHlsFfmpeg(format, sampleRate) {
    const hlsFlags = prepareHls(sessionId)
      ? 'delete_segments+append_list+omit_endlist'
      : 'delete_segments+omit_endlist';
    const lowLatencyInput  = ['-fflags', 'nobuffer', '-flags', 'low_delay'];
    const lowLatencyOutput = ['-flush_packets', '1'];

    const args = format === 'pcm'
      ? [
          ...lowLatencyInput,
          '-f', 's16le', '-ar', String(sampleRate), '-ac', '1', '-i', 'pipe:0',
          '-c:a', 'aac', '-b:a', '128k',
          ...lowLatencyOutput,
          '-vn', '-f', 'hls',
          '-hls_time', '2', '-hls_list_size', '15',
          '-hls_flags', hlsFlags,
          '-hls_segment_filename', '/tmp/hls/stream-%d.ts',
          HLS_URL,
        ]
      : [
          ...lowLatencyInput,
          '-f', 'webm', '-i', 'pipe:0',
          '-c:a', 'aac', '-b:a', '128k',
          ...lowLatencyOutput,
          '-vn', '-f', 'hls',
          '-hls_time', '2', '-hls_list_size', '15',
          '-hls_flags', hlsFlags,
          '-hls_segment_filename', '/tmp/hls/stream-%d.ts',
          HLS_URL,
        ];

    const proc = spawn('ffmpeg', args, { stdio: ['pipe', 'ignore', 'pipe'] });
    proc.stderr.on('data', (d) => {
      const line = d.toString().trim();
      if (line) console.log(`[ffmpeg-hls] ${line}`);
    });
    proc.on('error', (err) => { console.error('[ffmpeg-hls] spawn error:', err.message); cleanup(); });
    proc.on('close', (code) => {
      console.log(`[ffmpeg-hls] exited with code ${code}`);
      if (code !== 0 && ws.readyState === WebSocket.OPEN) {
        try { ws.send(JSON.stringify({ status: 'error', message: `ffmpeg exited (code ${code})` })); } catch (_) {}
      }
      cleanup();
    });
    return proc;
  }

  function startRecordingFfmpeg(format, sampleRate, outPath) {
    const args = format === 'pcm'
      ? [
          '-f', 's16le', '-ar', String(sampleRate), '-ac', '1', '-i', 'pipe:0',
          '-c:a', 'libmp3lame', '-b:a', '128k', '-y', outPath,
        ]
      : [
          '-f', 'webm', '-i', 'pipe:0',
          '-c:a', 'libmp3lame', '-b:a', '128k', '-y', outPath,
        ];

    const proc = spawn('ffmpeg', args, { stdio: ['pipe', 'ignore', 'pipe'] });
    proc.stderr.on('data', (d) => {
      const line = d.toString().trim();
      if (line) console.log(`[ffmpeg-rec] ${line}`);
    });
    proc.on('error', (err) => console.error('[ffmpeg-rec] spawn error:', err.message));
    proc.on('close', (code) => console.log(`[ffmpeg-rec] exited with code ${code}`));
    return proc;
  }

  function finalizeRecording(outPath, durationSeconds) {
    const body = JSON.stringify({
      session_id:       sessionId,
      category_id:      categoryId,
      file_path:        outPath,
      duration_seconds: Math.round(durationSeconds),
    });

    const reqOptions = {
      hostname: '127.0.0.1',
      port:     8090,
      path:     '/api/internal/finalize-recording',
      method:   'POST',
      headers: {
        'Content-Type':     'application/json',
        'Content-Length':   Buffer.byteLength(body),
        'X-Internal-Secret': INTERNAL_SECRET,
      },
    };

    const req = http.request(reqOptions, (res) => {
      let data = '';
      res.on('data', (chunk) => { data += chunk; });
      res.on('end', () => console.log(`[relay] Finalize response ${res.statusCode}: ${data}`));
    });
    req.on('error', (err) => console.error('[relay] Finalize POST error:', err.message));
    req.write(body);
    req.end();
  }

  function getDuration(filePath) {
    try {
      const result = spawnSync('ffprobe', [
        '-v', 'error', '-show_entries', 'format=duration',
        '-of', 'default=noprint_wrappers=1:nokey=1', filePath,
      ]);
      return parseFloat(result.stdout.toString().trim()) || 0;
    } catch (_) { return 0; }
  }

  function stopRecording() {
    if (!ffmpegRecording || !recordingPath) return;
    const rec = ffmpegRecording;
    ffmpegRecording = null;
    try { rec.stdin.end(); } catch (_) {}
    rec.on('close', () => {
      console.log(`[relay] Recording finalized → ${recordingPath}`);
      const duration = getDuration(recordingPath);
      console.log(`[relay] Duration: ${duration}s`);
      finalizeRecording(recordingPath, duration);
    });
  }

  function cleanup() {
    if (pingInterval) { clearInterval(pingInterval); pingInterval = null; }
    if (idleInterval)  { clearInterval(idleInterval);  idleInterval = null; }
    if (activeStream === ws) activeStream = null;
    if (ffmpegHls) {
      try { ffmpegHls.stdin.end(); } catch (_) {}
      try { ffmpegHls.kill('SIGTERM'); } catch (_) {}
      ffmpegHls = null;
    }
    stopRecording();
  }

  activeStream = ws;

  pingInterval = setInterval(() => {
    if (!pongReceived) {
      console.log('[relay] Client missed pong — terminating');
      try { ws.terminate(); } catch (_) {}
      cleanup();
      return;
    }
    pongReceived = false;
    try { ws.ping(); } catch (_) {}
  }, PING_MS);

  idleInterval = setInterval(() => {
    if (Date.now() - lastDataAt > IDLE_MS) {
      console.log('[relay] Client idle too long — terminating');
      try { ws.close(4002, 'Idle timeout'); } catch (_) {}
      cleanup();
    }
  }, Math.max(5_000, Math.floor(IDLE_MS / 2)));

  ws.on('pong', () => { pongReceived = true; });

  ws.on('message', (data) => {
    lastDataAt = Date.now();

    if (!configured) {
      let format     = 'webm';
      let sampleRate = 44100;
      try {
        const config = JSON.parse(data.toString());
        if (config.format === 'pcm' || config.format === 'webm') format = config.format;
        if (typeof config.sampleRate === 'number' && ALLOWED_SAMPLE_RATES.includes(config.sampleRate)) {
          sampleRate = config.sampleRate;
        }
      } catch (_) {
        console.log('[relay] No config message, defaulting to webm');
      }
      inputFormat = format;
      console.log(`[relay] Input format: ${inputFormat}${inputFormat === 'pcm' ? `, sample rate: ${sampleRate}` : ''}`);

      ffmpegHls = startHlsFfmpeg(inputFormat, sampleRate);

      if (recordingPath) {
        ffmpegRecording = startRecordingFfmpeg(inputFormat, sampleRate, recordingPath);
      }

      streamStartedAt = Date.now();
      configured = true;
      ws.send(JSON.stringify({ status: 'ok', message: 'Streaming started' }));
      return;
    }

    const chunk = Buffer.isBuffer(data) ? data : Buffer.from(data);
    if (ffmpegHls && ffmpegHls.stdin.writable)            ffmpegHls.stdin.write(chunk);
    if (ffmpegRecording && ffmpegRecording.stdin.writable) ffmpegRecording.stdin.write(chunk);
  });

  ws.on('close', (code) => {
    console.log(`[relay] Client disconnected (code=${code})`);
    cleanup();
  });

  ws.on('error', (err) => {
    console.error('[relay] WebSocket error:', err.message);
    cleanup();
  });
});

console.log(`[relay] Audio relay server listening on ws://0.0.0.0:${PORT}`);
