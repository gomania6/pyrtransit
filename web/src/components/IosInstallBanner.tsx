import { useState } from 'preact/hooks';
import type { Lang } from '../i18n';
import { t } from '../i18n';

const DISMISS_KEY = 'pyrtransit_ios_banner_dismissed';

function isIosSafariBrowser(): boolean {
  if (typeof navigator === 'undefined' || typeof window === 'undefined') return false;
  const ua = navigator.userAgent;
  const isIos = /iPhone|iPad|iPod/i.test(ua);
  const isStandalone =
    ('standalone' in navigator && (navigator as { standalone?: boolean }).standalone === true) ||
    window.matchMedia?.('(display-mode: standalone)').matches;
  const isSafari = /Safari/i.test(ua) && !/CriOS|FxiOS|EdgiOS/i.test(ua);
  return isIos && isSafari && !isStandalone;
}

export function IosInstallBanner({ lang }: { lang: Lang }) {
  const [visible, setVisible] = useState<boolean>(() => {
    if (!isIosSafariBrowser()) return false;
    try {
      return localStorage.getItem(DISMISS_KEY) !== '1';
    } catch {
      return true;
    }
  });

  if (!visible) return null;

  const handleClose = () => {
    setVisible(false);
    try {
      localStorage.setItem(DISMISS_KEY, '1');
    } catch {
      // ignore
    }
  };

  return (
    <div class="ios-banner" role="note">
      <span>{t(lang, 'iosInstallPrompt')}</span>
      <button type="button" class="ios-close" aria-label={t(lang, 'close')} onClick={handleClose}>
        ✕
      </button>
    </div>
  );
}
