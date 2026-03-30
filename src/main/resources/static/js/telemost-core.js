/**
 * Ядро SMK-chat: WebSocket-сигналинг и WebRTC (mesh, по одному RTCPeerConnection на пира).
 * UI (тайлы, чат, таймер) — в telemost-view.js (расширение прототипа).
 */

import { ICE_CONFIG } from './ice-config.js';

export class TeleMost {
    constructor(roomId, userName, stream, micOff, camOff) {
        this.roomId = roomId;
        this.userId = 'u_' + Date.now() + '_' + Math.random().toString(36).substr(2, 6);
        this.userName = userName;
        this.localStream = stream;
        this.screenStream = null;
        this.ws = null;

        this.isMuted = micOff;
        this.isCameraOff = camOff;
        this.isScreenSharing = false;
        this.isChatOpen = false;
        this.unreadCount = 0;

        this.peers = {};

        this.meetingStart = Date.now();
        this.timerInterval = null;
        this.pingInterval = null;

        this.pendingCandidates = {};
        this.remoteMediaStates = {};

        this._wsIntentionalClose = false;
        this._reconnectAttempt = 0;
        this._reconnectTimer = null;
        this._maxReconnectAttempts = 15;

        console.log('[TeleMost] userId:', this.userId, 'room:', this.roomId);
    }

    init() {
        this.addLocalTile();
        this.syncButtons();
        this.connectWS();
        this.startTimer();
    }

    connectWS() {
        if (this._reconnectTimer) {
            clearTimeout(this._reconnectTimer);
            this._reconnectTimer = null;
        }

        if (this.ws) {
            try {
                this.ws.onopen = null;
                this.ws.onmessage = null;
                this.ws.onclose = null;
                this.ws.onerror = null;
                if (this.ws.readyState === WebSocket.OPEN || this.ws.readyState === WebSocket.CONNECTING) {
                    this.ws.close();
                }
            } catch (e) {
                console.warn('[WS] cleanup:', e);
            }
            this.ws = null;
        }

        const proto = location.protocol === 'https:' ? 'wss:' : 'ws:';
        const url = `${proto}//${location.host}/ws/signaling`;
        console.log('[WS] Connecting to', url);

        this.ws = new WebSocket(url);

        this.ws.onopen = () => {
            console.log('[WS] Connected');
            if (this._reconnectAttempt > 0) {
                window.showToast?.('Связь с сервером восстановлена');
            }
            this._reconnectAttempt = 0;
            this.setConnectionStatus?.('connected');

            this.ws.send(
                JSON.stringify({
                    type: 'join',
                    roomId: this.roomId,
                    userId: this.userId,
                    userName: this.userName
                })
            );
            this.sendMediaState?.();

            this.pingInterval = setInterval(() => {
                if (this.ws && this.ws.readyState === WebSocket.OPEN) {
                    this.ws.send(JSON.stringify({ type: 'ping' }));
                }
            }, 30000);
        };

        this.ws.onmessage = e => {
            try {
                const msg = JSON.parse(e.data);
                this.handleMessage(msg);
            } catch (err) {
                console.error('[WS] Parse error:', err);
            }
        };

        this.ws.onclose = e => {
            console.warn('[WS] Closed:', e.code, e.reason);
            if (this.pingInterval) {
                clearInterval(this.pingInterval);
                this.pingInterval = null;
            }

            if (this._wsIntentionalClose) {
                this.setConnectionStatus?.('disconnected');
                return;
            }

            window.showToast?.('Связь с сервером потеряна, переподключение…');
            this.clearAllRemotePeers();
            this.scheduleReconnect();
        };

        this.ws.onerror = e => {
            console.error('[WS] Error:', e);
        };
    }

    clearAllRemotePeers() {
        for (const peerId of Object.keys(this.peers)) {
            const peer = this.peers[peerId];
            if (peer.stream) {
                peer.stream.getTracks().forEach(t => t.stop());
            }
            peer.pc.close();
            const tile = document.getElementById('tile-' + peerId);
            if (tile) tile.remove();
        }
        this.peers = {};
        this.pendingCandidates = {};
        this.remoteMediaStates = {};
        this.updateGrid?.();
        this.updateCount?.();
    }

    scheduleReconnect() {
        if (this._wsIntentionalClose) return;
        if (this._reconnectAttempt >= this._maxReconnectAttempts) {
            window.showToast?.('Соединение не восстановлено. Обновите страницу.');
            this.setConnectionStatus?.('failed');
            return;
        }
        const base = Math.min(30000, 1000 * Math.pow(2, this._reconnectAttempt));
        const jitter = Math.floor(Math.random() * 400);
        const delay = base + jitter;
        this.setConnectionStatus?.('reconnecting');
        this._reconnectTimer = setTimeout(() => {
            this._reconnectTimer = null;
            this._reconnectAttempt++;
            console.log('[WS] Reconnect attempt', this._reconnectAttempt);
            this.connectWS();
        }, delay);
    }

    send(data) {
        if (this.ws && this.ws.readyState === WebSocket.OPEN) {
            this.ws.send(JSON.stringify(data));
        }
    }

    handleMessage(msg) {
        switch (msg.type) {
            case 'existing-users':
                console.log('[Signal] Existing users:', msg.users.length);
                this.onExistingUsers(msg.users);
                break;

            case 'user-joined':
                console.log('[Signal] User joined:', msg.userName, msg.userId);
                this.onUserJoined(msg.userId, msg.userName);
                break;

            case 'user-left':
                console.log('[Signal] User left:', msg.userName, msg.userId);
                this.onUserLeft(msg.userId, msg.userName);
                break;

            case 'offer':
                console.log('[Signal] Offer from:', msg.userId);
                this.onOffer(msg);
                break;

            case 'answer':
                console.log('[Signal] Answer from:', msg.userId);
                this.onAnswer(msg);
                break;

            case 'ice-candidate':
                this.onIceCandidate(msg);
                break;

            case 'chat':
                this.onChat(msg);
                break;

            case 'media-state':
                this.onMediaState(msg);
                break;

            case 'pong':
                break;

            case 'error':
                console.warn('[Signal] error:', msg.code, msg.message);
                window.showToast?.(msg.message || msg.code || 'Ошибка сервера');
                break;

            default:
                console.warn('[Signal] Unknown type:', msg.type);
        }
    }

    onExistingUsers(users) {
        users.forEach(u => {
            console.log('[Peer] Creating connection to existing user:', u.userName);

            this.remoteMediaStates[u.userId] = {
                audio: u.audio,
                video: u.video
            };

            this.createPeerConnection(u.userId, u.userName, true);
        });
        this.updateCount();
    }

    onUserJoined(userId, userName) {
        this.addSystemMessage(`${userName} присоединился`);
        this.updateCount();
        window.showToast?.(`${userName} присоединился`);
    }

    onUserLeft(userId, userName) {
        this.destroyPeer(userId);
        this.addSystemMessage(`${userName} покинул встречу`);
        this.updateCount();
        window.showToast?.(`${userName} покинул встречу`);
    }

    createPeerConnection(peerId, peerName, initiator) {
        if (this.peers[peerId]) {
            console.log('[Peer] Destroying old connection for:', peerId);
            this.peers[peerId].pc.close();
        }

        console.log('[Peer] Creating PC for:', peerName, 'initiator:', initiator);

        const pc = new RTCPeerConnection(ICE_CONFIG);
        const remoteStream = new MediaStream();

        this.peers[peerId] = {
            pc,
            name: peerName,
            stream: remoteStream,
            makingOffer: false,
            ignoreOffer: false
        };

        this.pendingCandidates[peerId] = [];

        const streamToSend = this.isScreenSharing && this.screenStream ? this.screenStream : this.localStream;

        if (streamToSend) {
            streamToSend.getTracks().forEach(track => {
                console.log('[Peer] Adding track:', track.kind, 'to', peerName);
                pc.addTrack(track, streamToSend);
            });
        }

        if (this.isScreenSharing && this.screenStream && this.localStream) {
            this.localStream.getAudioTracks().forEach(track => {
                const senders = pc.getSenders();
                const hasAudio = senders.some(s => s.track && s.track.kind === 'audio');
                if (!hasAudio) {
                    pc.addTrack(track, this.localStream);
                }
            });
        }

        pc.ontrack = event => {
            console.log('[Peer] ontrack from', peerName, ':', event.track.kind);
            remoteStream.addTrack(event.track);

            this.ensureRemoteTile(peerId, peerName, remoteStream);

            event.track.onended = () => {
                console.log('[Peer] Track ended from', peerName, ':', event.track.kind);
            };

            event.track.onmute = () => {
                console.log('[Peer] Track muted from', peerName);
            };

            event.track.onunmute = () => {
                console.log('[Peer] Track unmuted from', peerName);
            };
        };

        pc.onicecandidate = event => {
            if (event.candidate) {
                this.send({
                    type: 'ice-candidate',
                    targetUserId: peerId,
                    candidate: event.candidate.toJSON()
                });
            }
        };

        pc.onicecandidateerror = event => {
            if (event.errorCode !== 701) {
                console.warn('[ICE] Candidate error:', event.errorCode, event.errorText);
            }
        };

        pc.oniceconnectionstatechange = () => {
            const state = pc.iceConnectionState;
            console.log('[ICE]', peerName, ':', state);

            if (state === 'connected' || state === 'completed') {
                console.log('[ICE] Связь с', peerName, '—', state);
            }

            if (state === 'failed') {
                console.warn('[ICE] Connection failed with', peerName, '- restarting ICE');
                pc.restartIce();
            }

            if (state === 'disconnected') {
                setTimeout(() => {
                    if (this.peers[peerId] && this.peers[peerId].pc.iceConnectionState === 'disconnected') {
                        console.warn('[ICE] Still disconnected with', peerName);
                        pc.restartIce();
                    }
                }, 5000);
            }
        };

        pc.onconnectionstatechange = () => {
            console.log('[PC]', peerName, ':', pc.connectionState);
            if (pc.connectionState === 'failed') {
                this.destroyPeer(peerId);
                window.showToast?.(`Потеряно соединение с ${peerName}`);
            }
        };

        pc.onnegotiationneeded = async () => {
            console.log('[Peer] Negotiation needed with', peerName);
            if (!initiator) return;

            try {
                const peer = this.peers[peerId];
                if (!peer) return;
                peer.makingOffer = true;

                const offer = await pc.createOffer();
                if (pc.signalingState !== 'stable') {
                    console.log('[Peer] Signaling state not stable, skipping offer');
                    return;
                }
                await pc.setLocalDescription(offer);

                this.send({
                    type: 'offer',
                    targetUserId: peerId,
                    sdp: pc.localDescription.toJSON()
                });
            } catch (e) {
                console.error('[Peer] Offer error:', e);
            } finally {
                if (this.peers[peerId]) {
                    this.peers[peerId].makingOffer = false;
                }
            }
        };

        // Не дублируем offer через setTimeout — onnegotiationneeded уже срабатывает после addTrack.
        // Дублирование вызывало glare и часть пар не доходила до stable.

        return pc;
    }

    async onOffer(msg) {
        const peerId = msg.userId;
        const peerName = msg.userName || peerId;

        if (!this.peers[peerId]) {
            this.createPeerConnection(peerId, peerName, false);
        }

        const peer = this.peers[peerId];
        const pc = peer.pc;

        const offerCollision = peer.makingOffer || pc.signalingState !== 'stable';
        const polite = this.userId > peerId;
        peer.ignoreOffer = !polite && offerCollision;

        if (peer.ignoreOffer) {
            console.log('[Peer] Ignoring colliding offer from', peerName);
            return;
        }

        try {
            // Perfect negotiation: «вежливый» пир откатывает свой локальный offer при коллизии
            if (offerCollision && polite && pc.signalingState === 'have-local-offer') {
                try {
                    await pc.setLocalDescription({ type: 'rollback' });
                } catch (rbErr) {
                    console.warn('[Peer] rollback не поддержан или ошибка:', rbErr);
                }
            }

            await pc.setRemoteDescription(new RTCSessionDescription(msg.sdp));

            await this.applyPendingCandidates(peerId);

            const answer = await pc.createAnswer();
            await pc.setLocalDescription(answer);

            this.send({
                type: 'answer',
                targetUserId: peerId,
                sdp: pc.localDescription.toJSON()
            });
            console.log('[Peer] Answer sent to', peerName);
        } catch (e) {
            console.error('[Peer] onOffer error:', e);
        }
    }

    async onAnswer(msg) {
        const peer = this.peers[msg.userId];
        if (!peer) {
            console.warn('[Peer] No peer for answer from', msg.userId);
            return;
        }

        try {
            await peer.pc.setRemoteDescription(new RTCSessionDescription(msg.sdp));
            console.log('[Peer] Remote description set for', peer.name);

            await this.applyPendingCandidates(msg.userId);
        } catch (e) {
            console.error('[Peer] onAnswer error:', e);
        }
    }

    async onIceCandidate(msg) {
        const peer = this.peers[msg.userId];

        if (!peer || !peer.pc.remoteDescription) {
            if (!this.pendingCandidates[msg.userId]) {
                this.pendingCandidates[msg.userId] = [];
            }
            this.pendingCandidates[msg.userId].push(msg.candidate);
            return;
        }

        try {
            await peer.pc.addIceCandidate(new RTCIceCandidate(msg.candidate));
        } catch (e) {
            if (!peer.ignoreOffer) {
                console.error('[ICE] addIceCandidate error:', e);
            }
        }
    }

    async applyPendingCandidates(peerId) {
        const candidates = this.pendingCandidates[peerId] || [];
        const peer = this.peers[peerId];
        if (!peer) return;

        for (const candidate of candidates) {
            try {
                await peer.pc.addIceCandidate(new RTCIceCandidate(candidate));
            } catch (e) {
                console.warn('[ICE] Pending candidate error:', e);
            }
        }
        this.pendingCandidates[peerId] = [];
    }

    destroyPeer(peerId) {
        const peer = this.peers[peerId];
        if (peer) {
            if (peer.stream) {
                peer.stream.getTracks().forEach(track => track.stop());
            }
            peer.pc.close();
            delete this.peers[peerId];
        }
        delete this.pendingCandidates[peerId];

        const tile = document.getElementById('tile-' + peerId);
        if (tile) {
            tile.style.animation = 'fadeOut 0.3s ease';
            setTimeout(() => {
                if (tile.parentNode) tile.remove();
                this.updateGrid();
            }, 300);
        }
        this.updateCount();
    }
}
