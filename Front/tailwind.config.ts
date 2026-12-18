import type { Config } from 'tailwindcss'

/**
 * 设计 token 层（X-02）。
 *
 * 只补齐「标度」不改变配色：圆角、阴影、层级交给语义类名，
 * 页面不再各写任意值（历史上出现过 34 种任意值阴影写法）。
 *
 * 用法：
 *   shadow-card     —— 普通内容卡片
 *   shadow-raised   —— 可交互/悬停卡片
 *   shadow-overlay  —— 弹窗与抽屉
 *   rounded-card / rounded-panel —— 卡片与面板圆角
 */
export default {
  content: ['./index.html', './src/**/*.{vue,ts,tsx}'],
  theme: {
    extend: {
      boxShadow: {
        card: '0 4px 20px -2px rgba(0, 0, 0, 0.03)',
        raised: '0 8px 30px rgba(0, 0, 0, 0.04)',
        overlay: '0 18px 45px rgba(0, 0, 0, 0.12)',
        'overlay-lg': '0 24px 60px rgba(0, 0, 0, 0.12)',
      },
      borderRadius: {
        card: '1.5rem',
        panel: '1.75rem',
      },
    },
  },
  plugins: [],
} satisfies Config
