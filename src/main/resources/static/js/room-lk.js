/**
 * Комната с SFU (LiveKit): токен с бэкенда, один медиасервер вместо mesh WebRTC.
 */

import { showToast } from './toast.js';

let preMicOff = false;
let preCamOff = false;
let preStream = null;

let lkRoom = null;
let meetingStart = 0;
let timerInterval = null;

(async function initLkPreview() {
    try {
        preStream = await navigator.mediaDevices.getUserMedia({
            video: { width: { ideal: 1280 }, height: { ideal: 720 }, facingMode: 'user' },
            audio: { echoCancellation: true, noiseSuppression: true }
        });
        document.getElementById('preview-video').srcObject = preStream;
    } catch (e) {
        console.warn('Камера:', e);
        document.getElementById('preview-avatar').style.display = 'flex';
        document.getElementById('preview-video').style.display = 'none';
        preCamOff = true;
        document.getElementById('pre-cam-btn').classList.add('off');
        document.getElementById('pre-cam-btn').querySelector('.material-icons-round').textContent = 'videocam_off';
        try {
            preStream = await navigator.mediaDevices.getUserMedia({ audio: true });
        } catch (e2) {
            preStream = new MediaStream();
            preMicOff = true;
            document.getElementById('pre-mic-btn').classList.add('off');
            document.getElementById('pre-mic-btn').querySelector('.material-icons-round').textContent = 'mic_off';
        }
    }
})();

window.togglePreLkMic = function () {
    preMicOff = !preMicOff;
    if (preStream) preStream.getAudioTracks().forEach(t => (t.enabled = !preMicOff));
    const btn = document.getElementById('pre-mic-btn');
    btn.classList.toggle('off', preMicOff);
    btn.querySelector('.material-icons-round').textContent = preMicOff ? 'mic_off' : 'mic';
};

window.togglePreLkCam = function () {
    preCamOff = !preCamOff;
    if (preStream) preStream.getVideoTracks().forEach(t => (t.enabled = !preCamOff));
    const btn = document.getElementById('pre-cam-btn');
    btn.classList.toggle('off', preCamOff);
    btn.querySelector('.material-icons-round').textContent = preCamOff ? 'videocam_off' : 'videocam';
    document.getElementById('preview-avatar').style.display = preCamOff ? 'flex' : 'none';
    const vid = document.getElementById('preview-video');
    vid.style.visibility = preCamOff ? 'hidden' : 'visible';
};

window.copyRoomLkLink = function () {
    const url = `${window.location.origin}/room-lk/${window.ROOM_ID}`;
    navigator.clipboard.writeText(url).then(() => showToast('Ссылка скопирована')).catch(() => showToast('Не удалось скопировать'));
};

window.joinLiveKitRoom = async function () {
    const nameInput = document.getElementById('user-name-input');
    const name = nameInput.value.trim();
    if (!name) {
        nameInput.classList.add('error');
        nameInput.focus();
        setTimeout(() => nameInput.classList.remove('error'), 2000);
        return;
    }

    const identity = 'lk_' + Date.now() + '_' + Math.random().toString(36).slice(2, 8);
    let data;
    try {
        const res = await fetch('/api/livekit/token', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({
                roomId: window.ROOM_ID,
                identity,
                name
            })
        });
        data = await res.json();
    } catch (e) {
        console.error(e);
        showToast('Не удалось получить токен');
        return;
    }

    if (!data.livekitEnabled) {
        showToast(data.message || 'LiveKit недоступен. Запустите сервер и проверьте application.yaml');
        return;
    }

    document.getElementById('pre-join-screen').style.display = 'none';
    document.getElementById('room-screen').style.display = 'flex';

    try {
        await connectLiveKit(data.url, data.token, identity, name, preStream, preMicOff, preCamOff);
    } catch (e) {
        console.error(e);
        showToast('Ошибка LiveKit: ' + (e.message || e));
        document.getElementById('pre-join-screen').style.display = 'flex';
        document.getElementById('room-screen').style.display = 'none';
    }
};

async function connectLiveKit(url, token, identity, displayName, localStream, micOff, camOff) {
    const { Room, RoomEvent, Track } = await import('https://esm.sh/livekit-client@2.5.4');

    const room = new Room({ adaptiveStream: true, dynacast: true });
    lkRoom = room;

    const grid = document.getElementById('video-grid');
    const tiles = new Map();

    function updateTileGrid() {
        const n = grid.children.length;
        let cols = n <= 1 ? 1 : n <= 4 ? 2 : 3;
        const rows = Math.ceil(n / cols) || 1;
        grid.style.gridTemplateColumns = `repeat(${cols}, minmax(0, 1fr))`;
        grid.style.gridTemplateRows = `repeat(${rows}, minmax(0, 1fr))`;
    }

    function addVideoToTile(identityKey, isLocal, videoTrack, label) {
        const title = label || identityKey;
        let wrap = tiles.get(identityKey);
        if (!wrap) {
            wrap = document.createElement('div');
            wrap.className = 'video-tile' + (isLocal ? ' local' : '');
            wrap.dataset.identity = identityKey;
            const overlay = document.createElement('div');
            overlay.className = 'tile-overlay';
            overlay.innerHTML = `<span class="tile-name">${escapeHtml(title)}</span>`;
            wrap.appendChild(overlay);
            grid.appendChild(wrap);
            tiles.set(identityKey, wrap);
        } else {
            const nm = wrap.querySelector('.tile-name');
            if (nm && label) nm.textContent = label;
        }
        const old = wrap.querySelector('video');
        if (old) old.remove();
        const video = document.createElement('video');
        video.autoplay = true;
        video.playsInline = true;
        video.muted = isLocal;
        videoTrack.attach(video);
        wrap.insertBefore(video, wrap.firstChild);
        updateTileGrid();
    }

    function escapeHtml(t) {
        const d = document.createElement('div');
        d.textContent = t;
        return d.innerHTML;
    }

    function updateCount() {
        const n = room.remoteParticipants.size + 1;
        document.getElementById('count-number').textContent = String(n);
    }

    room.on(RoomEvent.ParticipantConnected, () => updateCount());
    room.on(RoomEvent.ParticipantDisconnected, participant => {
        const w = tiles.get(participant.identity);
        if (w) {
            w.remove();
            tiles.delete(participant.identity);
        }
        updateTileGrid();
        updateCount();
    });

    room.on(RoomEvent.LocalTrackPublished, (publication, participant) => {
        if (publication.kind === Track.Kind.Video && publication.track) {
            addVideoToTile(participant.identity, true, publication.track, displayName);
        }
    });

    room.on(RoomEvent.TrackSubscribed, (track, publication, participant) => {
        if (participant.isLocal) return;
        if (track.kind === Track.Kind.Video) {
            const remoteLabel = participant.name || participant.identity;
            addVideoToTile(participant.identity, false, track, remoteLabel);
        }
        if (track.kind === Track.Kind.Audio) {
            const a = document.createElement('audio');
            a.autoplay = true;
            track.attach(a);
            a.style.display = 'none';
            document.body.appendChild(a);
        }
    });

    await room.connect(url, token);

    await room.localParticipant.setMicrophoneEnabled(!micOff);
    await room.localParticipant.setCameraEnabled(!camOff);

    syncLkButtons(!micOff, !camOff);

    meetingStart = Date.now();
    const el = document.getElementById('meeting-timer');
    timerInterval = setInterval(() => {
        const s = Math.floor((Date.now() - meetingStart) / 1000);
        const m = Math.floor(s / 60);
        el.textContent = `${m.toString().padStart(2, '0')}:${(s % 60).toString().padStart(2, '0')}`;
    }, 1000);

    showToast('Подключено к SFU');
}

function syncLkButtons(micOn, camOn) {
    const mic = document.getElementById('mic-btn');
    const cam = document.getElementById('cam-btn');
    mic.classList.toggle('off', !micOn);
    mic.querySelector('.material-icons-round').textContent = micOn ? 'mic' : 'mic_off';
    cam.classList.toggle('off', !camOn);
    cam.querySelector('.material-icons-round').textContent = camOn ? 'videocam' : 'videocam_off';
}

window.lkToggleMic = async function () {
    if (!lkRoom) return;
    const on = lkRoom.localParticipant.isMicrophoneEnabled;
    await lkRoom.localParticipant.setMicrophoneEnabled(!on);
    syncLkButtons(!on, lkRoom.localParticipant.isCameraEnabled);
};

window.lkToggleCam = async function () {
    if (!lkRoom) return;
    const on = lkRoom.localParticipant.isCameraEnabled;
    await lkRoom.localParticipant.setCameraEnabled(!on);
    syncLkButtons(lkRoom.localParticipant.isMicrophoneEnabled, !on);
};

window.lkLeave = async function () {
    if (timerInterval) clearInterval(timerInterval);
    timerInterval = null;
    if (lkRoom) {
        await lkRoom.disconnect();
        lkRoom = null;
    }
    if (preStream) preStream.getTracks().forEach(t => t.stop());
    window.location.href = '/';
};
