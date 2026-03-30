/**
 * Точка входа страницы комнаты: глобальные функции для onclick из HTML.
 * Подключается после window.ROOM_ID в room.html.
 */

import { showToast } from './toast.js';
import { togglePreMic, togglePreCam, joinMeeting, copyRoomLink } from './prejoin.js';

window.showToast = showToast;
Object.assign(window, {
    togglePreMic,
    togglePreCam,
    joinMeeting,
    copyRoomLink
});
