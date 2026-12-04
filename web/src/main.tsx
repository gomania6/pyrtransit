import { render } from 'preact';
import './styles.css';
import { App } from './App';

if ('serviceWorker' in navigator) {
  window.addEventListener('load', () => {
    navigator.serviceWorker.register('./sw.js').catch(() => {
      // Ignore SW registration failure in unsupported/private contexts
    });
  });
}

render(<App />, document.getElementById('app')!);
