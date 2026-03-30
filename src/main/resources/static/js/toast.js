/** Всплывающие уведомления на странице комнаты. */

export function showToast(text) {
    const existing = document.querySelector('.toast');
    if (existing) existing.remove();
    const t = document.createElement('div');
    t.className = 'toast';
    t.textContent = text;
    document.body.appendChild(t);
    setTimeout(() => {
        if (t.parentNode) t.remove();
    }, 3000);
}
