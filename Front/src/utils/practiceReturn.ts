import type { LocationQuery } from 'vue-router'

export function practiceReturn(source: LocationQuery) {
  const query: Record<string, string> = {}
  for (const key of ['keyword', 'moduleId', 'difficulty', 'pointId', 'page', 'favoritePage']) {
    const value = source[key]
    if (typeof value === 'string' && (key === 'keyword' || /^[1-9]\d*$/.test(value))) query[key] = value
  }
  return { path: '/app/practice', query }
}
