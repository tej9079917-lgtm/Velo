'use strict';

const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('veloPip', {
  onLoad: (cb) => {
    const listener = (_e, payload) => cb(payload);
    ipcRenderer.on('velo-pip:load', listener);
    return () => ipcRenderer.removeListener('velo-pip:load', listener);
  },
  returnToMain: (statePayload) => ipcRenderer.invoke('pip:return-to-main', statePayload),
  closeWindow: () => ipcRenderer.invoke('pip:close')
});
