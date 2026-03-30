/**
 * UI комнаты: сетка видео, управление медиа, чат, таймер.
 * Расширяет TeleMost из telemost-core.js.
 */

import { TeleMost } from './telemost-core.js';
import { showToast } from './toast.js';

TeleMost.prototype.addLocalTile = function () {
    const grid = document.getElementById('video-grid');
    const tile = this.buildTile('local', this.userName + ' (Вы)', true);
    const video = tile.querySelector('video');
    video.srcObject = this.localStream;
    video.muted = true;
    video.setAttribute('playsinline', '');
    video.play().catch(() => {});

    if (this.isCameraOff) tile.classList.add('camera-off');
    if (this.isMuted) tile.classList.add('mic-off');

    grid.appendChild(tile);
    this.updateGrid();
};

TeleMost.prototype.ensureRemoteTile = function (peerId, peerName, stream) {
    let tile = document.getElementById('tile-' + peerId);
    if (tile) {
        const video = tile.querySelector('video');
        if (video.srcObject !== stream) {
            video.srcObject = stream;
            video.play().catch(() => {});
        }
        return;
    }

    const grid = document.getElementById('video-grid');
    tile = this.buildTile(peerId, peerName, false);

    const state = this.remoteMediaStates[peerId];
    if (state) {
        tile.classList.toggle('camera-off', !state.video);
        tile.classList.toggle('mic-off', !state.audio);
        delete this.remoteMediaStates[peerId];
    }

    const video = tile.querySelector('video');
    video.srcObject = stream;
    video.setAttribute('playsinline', '');

    const tryPlay = () => {
        video.play().catch(() => {
            setTimeout(tryPlay, 1000);
        });
    };
    tryPlay();

    grid.appendChild(tile);
    this.updateGrid();
};

TeleMost.prototype.buildTile = function (id, name, isLocal) {
    const tile = document.createElement('div');
    tile.className = 'video-tile' + (isLocal ? ' local' : '');
    tile.id = 'tile-' + id;

    const initials = name
        .replace(/\s*\(Вы\)/, '')
        .split(' ')
        .map(w => w[0] || '')
        .join('')
        .substring(0, 2)
        .toUpperCase();

    tile.innerHTML = `
            <video autoplay playsinline></video>
            <div class="tile-avatar">
                <div class="avatar-circle">${initials}</div>
            </div>
            <div class="tile-overlay">
                <span class="tile-name">${this.escapeHtml(name)}</span>
                <span class="tile-mic-off">
                    <span class="material-icons-round">mic_off</span>
                </span>
            </div>
        `;
    return tile;
};

/**
 * Сетка: явные строки/колонки minmax(0,1fr), без фиксированных 45vh — иначе при 4 участниках
 * нижний ряд уезжал за пределы экрана и казалось, что «кого-то не видно».
 */
TeleMost.prototype.updateGrid = function () {
    const grid = document.getElementById('video-grid');
    const count = grid.children.length;

    let cols;
    if (count <= 1) cols = 1;
    else if (count <= 2) cols = 2;
    else if (count <= 4) cols = 2;
    else if (count <= 6) cols = 3;
    else if (count <= 9) cols = 3;
    else cols = 4;

    const rows = Math.ceil(count / cols) || 1;

    grid.style.gridTemplateColumns = `repeat(${cols}, minmax(0, 1fr))`;
    grid.style.gridTemplateRows = `repeat(${rows}, minmax(0, 1fr))`;

    const tiles = grid.querySelectorAll('.video-tile');
    tiles.forEach(t => {
        t.style.aspectRatio = '';
        t.style.maxHeight = '';
        // Для 1–2 участников сохраняем киноформат; при 3+ ячейки сами делят высоту (иначе 16/9 ломал сетку)
        if (count <= 2) {
            t.style.aspectRatio = '16/9';
        } else if (count > 9) {
            t.style.aspectRatio = '4/3';
        }
    });
};

TeleMost.prototype.toggleMic = function () {
    this.isMuted = !this.isMuted;
    if (this.localStream) {
        this.localStream.getAudioTracks().forEach(t => (t.enabled = !this.isMuted));
    }

    const btn = document.getElementById('mic-btn');
    btn.classList.toggle('off', this.isMuted);
    btn.querySelector('.material-icons-round').textContent = this.isMuted ? 'mic_off' : 'mic';

    const tile = document.getElementById('tile-local');
    if (tile) tile.classList.toggle('mic-off', this.isMuted);

    this.sendMediaState();
};

TeleMost.prototype.toggleCamera = function () {
    this.isCameraOff = !this.isCameraOff;
    if (this.localStream) {
        this.localStream.getVideoTracks().forEach(t => (t.enabled = !this.isCameraOff));
    }

    const btn = document.getElementById('cam-btn');
    btn.classList.toggle('off', this.isCameraOff);
    btn.querySelector('.material-icons-round').textContent = this.isCameraOff ? 'videocam_off' : 'videocam';

    const tile = document.getElementById('tile-local');
    if (tile) tile.classList.toggle('camera-off', this.isCameraOff);

    this.sendMediaState();
};

TeleMost.prototype.toggleScreenShare = async function () {
    if (this.isScreenSharing) {
        await this.stopScreenShare();
    } else {
        await this.startScreenShare();
    }
};

TeleMost.prototype.startScreenShare = async function () {
    try {
        this.screenStream = await navigator.mediaDevices.getDisplayMedia({
            video: { cursor: 'always' },
            audio: false
        });

        const screenTrack = this.screenStream.getVideoTracks()[0];

        for (const [, peer] of Object.entries(this.peers)) {
            const sender = peer.pc.getSenders().find(s => s.track && s.track.kind === 'video');
            if (sender) {
                try {
                    await sender.replaceTrack(screenTrack);
                    console.log('[Screen] Replaced track for', peer.name);
                } catch (e) {
                    console.error('[Screen] replaceTrack error for', peer.name, e);
                }
            }
        }

        const localVideo = document.querySelector('#tile-local video');
        if (localVideo) {
            localVideo.srcObject = this.screenStream;
            localVideo.play().catch(() => {});
        }
        const localTile = document.getElementById('tile-local');
        if (localTile) {
            localTile.classList.remove('local');
            localTile.classList.remove('camera-off');
        }

        screenTrack.onended = () => this.stopScreenShare();

        this.isScreenSharing = true;
        const btn = document.getElementById('screen-btn');
        btn.classList.add('active');
        btn.querySelector('.material-icons-round').textContent = 'stop_screen_share';

        showToast('Демонстрация экрана включена');
    } catch (e) {
        console.log('[Screen] Sharing cancelled or error:', e.name);
    }
};

TeleMost.prototype.stopScreenShare = async function () {
    const camTrack = this.localStream ? this.localStream.getVideoTracks()[0] : null;

    for (const [, peer] of Object.entries(this.peers)) {
        const sender = peer.pc.getSenders().find(s => s.track && s.track.kind === 'video');
        if (sender && camTrack) {
            try {
                await sender.replaceTrack(camTrack);
            } catch (e) {
                console.error('[Screen] restore track error:', e);
            }
        }
    }

    if (this.screenStream) {
        this.screenStream.getTracks().forEach(t => t.stop());
        this.screenStream = null;
    }

    const localVideo = document.querySelector('#tile-local video');
    if (localVideo && this.localStream) {
        localVideo.srcObject = this.localStream;
        localVideo.play().catch(() => {});
    }
    const localTile = document.getElementById('tile-local');
    if (localTile) {
        localTile.classList.add('local');
        if (this.isCameraOff) localTile.classList.add('camera-off');
    }

    this.isScreenSharing = false;
    const btn = document.getElementById('screen-btn');
    btn.classList.remove('active');
    btn.querySelector('.material-icons-round').textContent = 'screen_share';

    showToast('Демонстрация экрана остановлена');
};

TeleMost.prototype.sendMediaState = function () {
    this.send({
        type: 'media-state',
        video: !this.isCameraOff,
        audio: !this.isMuted
    });
};

TeleMost.prototype.onMediaState = function (msg) {
    const tile = document.getElementById('tile-' + msg.userId);
    if (!tile) return;
    tile.classList.toggle('camera-off', !msg.video);
    tile.classList.toggle('mic-off', !msg.audio);
};

TeleMost.prototype.toggleChat = function () {
    this.isChatOpen = !this.isChatOpen;
    const panel = document.getElementById('chat-panel');
    const btn = document.getElementById('chat-btn');
    panel.classList.toggle('open', this.isChatOpen);
    btn.classList.toggle('active', this.isChatOpen);

    if (this.isChatOpen) {
        this.unreadCount = 0;
        document.getElementById('chat-badge').style.display = 'none';
        const input = document.getElementById('chat-input');
        setTimeout(() => input.focus(), 350);
        const msgs = document.getElementById('chat-messages');
        msgs.scrollTop = msgs.scrollHeight;
    }

    setTimeout(() => this.updateGrid(), 400);
};

TeleMost.prototype.sendChat = function () {
    const input = document.getElementById('chat-input');
    const text = input.value.trim();
    if (!text) return;

    this.send({ type: 'chat', message: text });
    input.value = '';
    input.focus();
};

TeleMost.prototype.onChat = function (msg) {
    const container = document.getElementById('chat-messages');
    const isOwn = msg.userId === this.userId;
    const time = new Date(msg.timestamp);
    const timeStr =
        time.getHours().toString().padStart(2, '0') + ':' + time.getMinutes().toString().padStart(2, '0');

    const div = document.createElement('div');
    div.className = 'chat-msg' + (isOwn ? ' own' : '');
    div.innerHTML = `
            <div class="chat-msg-header">
                <span class="chat-msg-name">${isOwn ? 'Вы' : this.escapeHtml(msg.userName)}</span>
                <span class="chat-msg-time">${timeStr}</span>
            </div>
            <div class="chat-msg-body">${this.escapeHtml(msg.message)}</div>
        `;
    container.appendChild(div);
    container.scrollTop = container.scrollHeight;

    if (!isOwn && !this.isChatOpen) {
        this.unreadCount++;
        const badge = document.getElementById('chat-badge');
        badge.textContent = this.unreadCount > 99 ? '99+' : this.unreadCount;
        badge.style.display = 'flex';
    }
};

TeleMost.prototype.addSystemMessage = function (text) {
    const container = document.getElementById('chat-messages');
    const div = document.createElement('div');
    div.className = 'chat-msg system';
    div.innerHTML = `<div class="chat-msg-body">${this.escapeHtml(text)}</div>`;
    container.appendChild(div);
    container.scrollTop = container.scrollHeight;
};

TeleMost.prototype.startTimer = function () {
    const el = document.getElementById('meeting-timer');
    this.timerInterval = setInterval(() => {
        const s = Math.floor((Date.now() - this.meetingStart) / 1000);
        const m = Math.floor(s / 60);
        const h = Math.floor(m / 60);
        if (h > 0) {
            el.textContent = `${h}:${(m % 60).toString().padStart(2, '0')}:${(s % 60).toString().padStart(2, '0')}`;
        } else {
            el.textContent = `${m.toString().padStart(2, '0')}:${(s % 60).toString().padStart(2, '0')}`;
        }
    }, 1000);
};

TeleMost.prototype.updateCount = function () {
    const count = Object.keys(this.peers).length + 1;
    const el = document.getElementById('count-number');
    if (el) el.textContent = count;
};

TeleMost.prototype.syncButtons = function () {
    if (this.isMuted) {
        const btn = document.getElementById('mic-btn');
        btn.classList.add('off');
        btn.querySelector('.material-icons-round').textContent = 'mic_off';
    }
    if (this.isCameraOff) {
        const btn = document.getElementById('cam-btn');
        btn.classList.add('off');
        btn.querySelector('.material-icons-round').textContent = 'videocam_off';
    }
};

TeleMost.prototype.escapeHtml = function (text) {
    const d = document.createElement('div');
    d.textContent = text;
    return d.innerHTML;
};

TeleMost.prototype.setConnectionStatus = function (state) {
    const el = document.getElementById('ws-status');
    if (!el) return;
    el.classList.remove('ws-reconnecting', 'ws-failed');
    if (state === 'reconnecting') {
        el.textContent = 'Переподключение…';
        el.classList.add('ws-reconnecting');
    } else if (state === 'failed') {
        el.textContent = 'Нет связи';
        el.classList.add('ws-failed');
    } else {
        el.textContent = '';
    }
};

TeleMost.prototype.leave = function () {
    this._wsIntentionalClose = true;
    if (this._reconnectTimer) {
        clearTimeout(this._reconnectTimer);
        this._reconnectTimer = null;
    }
    if (this.ws) this.ws.close();
    if (this.localStream) this.localStream.getTracks().forEach(t => t.stop());
    if (this.screenStream) this.screenStream.getTracks().forEach(t => t.stop());
    Object.values(this.peers).forEach(p => p.pc.close());
    if (this.timerInterval) clearInterval(this.timerInterval);
    if (this.pingInterval) clearInterval(this.pingInterval);
    window.location.href = '/';
};
