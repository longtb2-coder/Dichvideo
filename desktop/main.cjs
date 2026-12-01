const { app, BrowserWindow, dialog, ipcMain, protocol, net } = require('electron');
const path = require('node:path');
const { pathToFileURL } = require('node:url');
const { randomUUID } = require('node:crypto');
const selectedVideos = new Map();

protocol.registerSchemesAsPrivileged([{ scheme: 'dichvideo', privileges: { standard: true, secure: true, supportFetchAPI: true, stream: true } }]);

function createWindow() {
  const win = new BrowserWindow({
    width: 1480, height: 920, minWidth: 1120, minHeight: 720,
    backgroundColor: '#0b0d12', title: 'DICHVIDEO',
    webPreferences: { preload: path.join(__dirname, 'preload.cjs'), contextIsolation: true, nodeIntegration: false, sandbox: true }
  });
  win.loadFile(path.join(__dirname, 'src', 'index.html'));
}

ipcMain.handle('video:open', async () => {
  const result = await dialog.showOpenDialog({ properties: ['openFile'], filters: [{ name: 'Video', extensions: ['mp4', 'mkv', 'mov', 'webm', 'avi', 'm4v'] }] });
  if (result.canceled) return [];
  return result.filePaths.map(filePath => { const token = randomUUID(); selectedVideos.set(token, filePath); return { token, name: path.basename(filePath) }; });
});
app.whenReady().then(() => {
  protocol.handle('dichvideo', request => {
    const token = new URL(request.url).pathname.slice(1);
    const filePath = selectedVideos.get(token);
    return filePath ? net.fetch(pathToFileURL(filePath).toString()) : new Response('Not found', { status: 404 });
  });
  createWindow(); app.on('activate', () => { if (BrowserWindow.getAllWindows().length === 0) createWindow(); });
});
app.on('window-all-closed', () => { if (process.platform !== 'darwin') app.quit(); });
