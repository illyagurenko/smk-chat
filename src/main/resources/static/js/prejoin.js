/**
 * Экран до входа в комнату: превью камеры/мика, состояние кнопок.
 * Зависит от window.ROOM_ID (задаётся в room.html).
 */

import { TeleMost } from './telemost-core.js';
import './telemost-view.js';
import { showToast } from './toast.js';

let app = null;
let preMicOff = false;
let preCamOff = false;
let preStream = null;

(async function initPreview() {
    try {
        preStream = await navigator.mediaDevices.getUserMedia({
            video: {
                width: { ideal: 1280, max: 1920 },
                height: { ideal: 720, max: 1080 },
                facingMode: 'user',
                frameRate: { ideal: 30, max: 30 }
            },
            audio: {
                echoCancellation: true,
                noiseSuppression: true,
                autoGainControl: true
            }
        });
        document.getElementById('preview-video').srcObject = preStream;
    } catch (e) {
        console.warn('Камера недоступна:', e.name, e.message);
        document.getElementById('preview-avatar').style.display = 'flex';
        document.getElementById('preview-video').style.display = 'none';
        preCamOff = true;
        const btn = document.getElementById('pre-cam-btn');
        btn.classList.add('off');
        btn.querySelector('.material-icons-round').textContent = 'videocam_off';

        try {
            preStream = await navigator.mediaDevices.getUserMedia({
                audio: { echoCancellation: true, noiseSuppression: true }
            });
        } catch (e2) {
            console.warn('Микрофон тоже недоступен:', e2);
            preStream = new MediaStream();
            preMicOff = true;
            const micBtn = document.getElementById('pre-mic-btn');
            micBtn.classList.add('off');
            micBtn.querySelector('.material-icons-round').textContent = 'mic_off';
        }
    }
})();

export function togglePreMic() {
    preMicOff = !preMicOff;
    if (preStream) {
        preStream.getAudioTracks().forEach(t => (t.enabled = !preMicOff));
    }
    const btn = document.getElementById('pre-mic-btn');
    btn.classList.toggle('off', preMicOff);
    btn.querySelector('.material-icons-round').textContent = preMicOff ? 'mic_off' : 'mic';
}

export function togglePreCam() {
    preCamOff = !preCamOff;
    if (preStream) {
        preStream.getVideoTracks().forEach(t => (t.enabled = !preCamOff));
    }
    const btn = document.getElementById('pre-cam-btn');
    btn.classList.toggle('off', preCamOff);
    btn.querySelector('.material-icons-round').textContent = preCamOff ? 'videocam_off' : 'videocam';
    document.getElementById('preview-avatar').style.display = preCamOff ? 'flex' : 'none';
    const vid = document.getElementById('preview-video');
    vid.style.visibility = preCamOff ? 'hidden' : 'visible';
}

export function joinMeeting() {
    const nameInput = document.getElementById('user-name-input');
    const name = nameInput.value.trim();
    if (!name) {
        nameInput.classList.add('error');
        nameInput.focus();
        setTimeout(() => nameInput.classList.remove('error'), 2000);
        return;
    }

    const roomId = window.ROOM_ID;
    document.getElementById('pre-join-screen').style.display = 'none';
    document.getElementById('room-screen').style.display = 'flex';

    app = new TeleMost(roomId, name, preStream, preMicOff, preCamOff);
    window.app = app;
    app.init();
}

export function copyRoomLink() {
    const url = `${window.location.origin}/room/${window.ROOM_ID}`;
    navigator.clipboard
        .writeText(url)
        .then(() => showToast('Ссылка скопирована!'))
        .catch(() => {
            const input = document.createElement('input');
            input.value = url;
            document.body.appendChild(input);
            input.select();
            document.execCommand('copy');
            document.body.removeChild(input);
            showToast('Ссылка скопирована!');
        });
}

export { showToast };
