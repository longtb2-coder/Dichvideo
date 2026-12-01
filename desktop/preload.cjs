const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('dichvideo', Object.freeze({
  chooseVideos: () => ipcRenderer.invoke('video:open'),
  runTask: task => ipcRenderer.invoke('task:run', task),
  cancelTask: id => ipcRenderer.invoke('task:cancel', id),
  saveSubtitles: payload => ipcRenderer.invoke('subtitle:save', payload),
  onTaskProgress: callback => {
    const listener = (_event, progress) => callback(progress);
    ipcRenderer.on('task:progress', listener);
    return () => ipcRenderer.removeListener('task:progress', listener);
  },
}));
