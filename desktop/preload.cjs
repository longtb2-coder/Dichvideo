const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('dichvideo', Object.freeze({ chooseVideos: () => ipcRenderer.invoke('video:open') }));
