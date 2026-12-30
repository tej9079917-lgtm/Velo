'use strict';

const os = require('os');
const https = require('https');

/**
 * Lightweight main-process telemetry sampler for Velo Browser for Windows.
 * Computes real CPU utilization deltas via os.cpus(), process RSS memory in MB,
 * and non-blocking network latency probes.
 */
function createSystemTelemetry() {
  let prevCpuTotals = readCpuTotals();
  let lastLatencyMs = null;
  let lastOnline = true;
  let lastProbeAt = 0;
  let probeInFlight = false;

  function readCpuTotals() {
    const cpus = os.cpus() || [];
    let idle = 0;
    let total = 0;
    for (const cpu of cpus) {
      const t = cpu.times || {};
      const cpuTotal = (t.user || 0) + (t.nice || 0) + (t.sys || 0) + (t.idle || 0) + (t.irq || 0);
      idle += t.idle || 0;
      total += cpuTotal;
    }
    return { idle, total, cores: cpus.length || 1 };
  }

  function sampleCpuPercent() {
    const next = readCpuTotals();
    const idleDiff = next.idle - prevCpuTotals.idle;
    const totalDiff = next.total - prevCpuTotals.total;
    prevCpuTotals = next;
    if (totalDiff <= 0) return 0;
    const usage = ((totalDiff - idleDiff) / totalDiff) * 100;
    return Math.max(0, Math.min(100, Math.round(usage)));
  }

  function probeLatencyAsync() {
    const now = Date.now();
    if (probeInFlight || now - lastProbeAt < 18000) return;
    probeInFlight = true;
    lastProbeAt = now;

    const startedAt = Date.now();
    const req = https.request(
      {
        hostname: '1.1.1.1',
        port: 443,
        path: '/cdn-cgi/trace',
        method: 'HEAD',
        timeout: 2800
      },
      (res) => {
        res.resume();
        lastLatencyMs = Math.max(1, Date.now() - startedAt);
        lastOnline = true;
        probeInFlight = false;
      }
    );

    req.on('timeout', () => {
      req.destroy();
      lastOnline = false;
      lastLatencyMs = null;
      probeInFlight = false;
    });

    req.on('error', () => {
      lastOnline = false;
      lastLatencyMs = null;
      probeInFlight = false;
    });

    try {
      req.end();
    } catch {
      probeInFlight = false;
    }
  }

  function getSnapshot({ triggerLatencyProbe = true } = {}) {
    if (triggerLatencyProbe) {
      probeLatencyAsync();
    }
    const cpuPercent = sampleCpuPercent();
    const mem = process.memoryUsage();
    const appRamMb = Math.max(1, Math.round((mem.rss || 0) / (1024 * 1024)));
    const totalRamGb = Number((os.totalmem() / (1024 * 1024 * 1024)).toFixed(1));
    const freeRamGb = Number((os.freemem() / (1024 * 1024 * 1024)).toFixed(1));
    const systemRamPercent = os.totalmem() > 0
      ? Math.max(0, Math.min(100, Math.round(((os.totalmem() - os.freemem()) / os.totalmem()) * 100)))
      : 0;

    return {
      cpuPercent,
      appRamMb,
      totalRamGb,
      freeRamGb,
      systemRamPercent,
      online: lastOnline,
      latencyMs: lastLatencyMs,
      timestamp: Date.now()
    };
  }

  return {
    getSnapshot
  };
}

module.exports = {
  createSystemTelemetry
};
