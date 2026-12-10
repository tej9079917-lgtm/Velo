'use strict';

const { execFile } = require('child_process');
const { safeStorage } = require('electron');

// Fixed, constant WinRT scripts (no user input is ever interpolated into PowerShell)
const PS_WINRT_PREAMBLE = [
  '$ErrorActionPreference = "Stop"',
  'Add-Type -AssemblyName System.Runtime.WindowsRuntime',
  '$asTaskGeneric = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object { $_.Name -eq "AsTask" -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq "IAsyncOperation`1" })[0]',
  'Function Await-WinRt($WinRtTask, $ResultType) {',
  '  $asTask = $asTaskGeneric.MakeGenericMethod($ResultType)',
  '  $netTask = $asTask.Invoke($null, @($WinRtTask))',
  '  $netTask.Wait(-1) | Out-Null',
  '  return $netTask.Result',
  '}',
  '[void][Windows.Security.Credentials.UI.UserConsentVerifier, Windows.Security.Credentials.UI, ContentType=WindowsRuntime]',
  '[void][Windows.Security.Credentials.UI.UserConsentVerifierAvailability, Windows.Security.Credentials.UI, ContentType=WindowsRuntime]',
  '[void][Windows.Security.Credentials.UI.UserConsentVerificationResult, Windows.Security.Credentials.UI, ContentType=WindowsRuntime]'
].join('\n');

const CHECK_AVAILABILITY_SCRIPT = [
  PS_WINRT_PREAMBLE,
  '$op = [Windows.Security.Credentials.UI.UserConsentVerifier]::CheckAvailabilityAsync()',
  '$res = Await-WinRt $op ([Windows.Security.Credentials.UI.UserConsentVerifierAvailability])',
  'Write-Output $res.ToString()'
].join('\n');

const VERIFY_UNLOCK_SCRIPT = [
  PS_WINRT_PREAMBLE,
  '$op = [Windows.Security.Credentials.UI.UserConsentVerifier]::RequestVerificationAsync("Unlock Velo 3-Layer Password Vault")',
  '$res = Await-WinRt $op ([Windows.Security.Credentials.UI.UserConsentVerificationResult])',
  'Write-Output $res.ToString()'
].join('\n');

const VERIFY_ENABLE_SCRIPT = [
  PS_WINRT_PREAMBLE,
  '$op = [Windows.Security.Credentials.UI.UserConsentVerifier]::RequestVerificationAsync("Enable Windows Hello for Velo 3-Layer Password Vault")',
  '$res = Await-WinRt $op ([Windows.Security.Credentials.UI.UserConsentVerificationResult])',
  'Write-Output $res.ToString()'
].join('\n');

function runEncodedPowerShell(scriptText, timeoutMs = 60000) {
  return new Promise((resolve, reject) => {
    const encoded = Buffer.from(scriptText, 'utf16le').toString('base64');
    execFile(
      'powershell.exe',
      ['-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass', '-EncodedCommand', encoded],
      { windowsHide: true, timeout: timeoutMs, maxBuffer: 256 * 1024 },
      (err, stdout, stderr) => {
        if (err) {
          reject(new Error((stderr || err.message || 'Windows Hello check failed').trim()));
          return;
        }
        resolve(String(stdout || '').trim());
      }
    );
  });
}

async function checkWindowsHelloAvailability() {
  if (process.platform !== 'win32') {
    return {
      available: false,
      status: 'UnsupportedPlatform',
      reason: 'Windows Hello is available on Windows 10 and Windows 11.'
    };
  }
  if (!safeStorage || !safeStorage.isEncryptionAvailable()) {
    return {
      available: false,
      status: 'DpapiUnavailable',
      reason: 'Windows DPAPI credential protection is unavailable.'
    };
  }
  try {
    const output = await runEncodedPowerShell(CHECK_AVAILABILITY_SCRIPT, 10000);
    const lines = output.split(/\r?\n/).map((s) => s.trim()).filter(Boolean);
    const status = lines[lines.length - 1] || 'Unknown';
    if (status === 'Available') {
      return {
        available: true,
        status,
        reason: 'Windows Hello (Fingerprint, Face, or PIN) is ready.'
      };
    }
    const reasonMap = {
      NotConfiguredForUser: 'Set up Windows Hello (Fingerprint, Face, or PIN) in Windows Settings -> Accounts -> Sign-in options.',
      DeviceNotPresent: 'No Windows Hello biometric or PIN provider was detected on this PC.',
      DisabledByPolicy: 'Windows Hello is disabled by system policy.',
      DeviceBusy: 'Windows Hello biometric device is currently busy.'
    };
    return {
      available: false,
      status,
      reason: reasonMap[status] || `Windows Hello status: ${status}`
    };
  } catch (err) {
    return {
      available: false,
      status: 'Error',
      reason: err.message || 'Unable to query Windows Hello availability.'
    };
  }
}

async function requestWindowsHelloVerification(purpose = 'unlock') {
  if (process.platform !== 'win32') {
    return {
      verified: false,
      canceled: false,
      result: 'UnsupportedPlatform',
      error: 'Windows Hello is only available on Windows 10/11.'
    };
  }
  const script = purpose === 'enable' ? VERIFY_ENABLE_SCRIPT : VERIFY_UNLOCK_SCRIPT;
  try {
    const output = await runEncodedPowerShell(script, 90000);
    const lines = output.split(/\r?\n/).map((s) => s.trim()).filter(Boolean);
    const result = lines[lines.length - 1] || 'Unknown';
    if (result === 'Verified') {
      return { verified: true, canceled: false, result };
    }
    const canceled = result === 'Canceled';
    const errorMap = {
      Canceled: 'Windows Hello prompt canceled.',
      DeviceNotPresent: 'Windows Hello hardware not found.',
      NotConfiguredForUser: 'Windows Hello is not configured for this Windows account.',
      DisabledByPolicy: 'Windows Hello is disabled by policy.',
      DeviceBusy: 'Windows Hello device is busy. Try again.',
      RetriesExhausted: 'Too many failed Windows Hello attempts. Use your Master Passphrase.'
    };
    return {
      verified: false,
      canceled,
      result,
      error: errorMap[result] || `Windows Hello verification returned: ${result}`
    };
  } catch (err) {
    return {
      verified: false,
      canceled: false,
      result: 'Error',
      error: err.message || 'Windows Hello prompt failed.'
    };
  }
}

function protectMasterKeyWithDpapi(masterKeyBuf) {
  if (!safeStorage || !safeStorage.isEncryptionAvailable()) {
    throw new Error('Windows DPAPI key protection is unavailable.');
  }
  const encrypted = safeStorage.encryptString(masterKeyBuf.toString('base64'));
  return encrypted.toString('base64');
}

function unprotectMasterKeyWithDpapi(protectedBase64) {
  if (!safeStorage || !safeStorage.isEncryptionAvailable()) {
    throw new Error('Windows DPAPI key protection is unavailable.');
  }
  const base64Str = safeStorage.decryptString(Buffer.from(String(protectedBase64 || ''), 'base64'));
  return Buffer.from(base64Str, 'base64');
}

module.exports = {
  checkWindowsHelloAvailability,
  requestWindowsHelloVerification,
  protectMasterKeyWithDpapi,
  unprotectMasterKeyWithDpapi
};
