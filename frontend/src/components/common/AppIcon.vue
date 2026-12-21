<script setup lang="ts">
withDefaults(defineProps<{ name: string; size?: number; filled?: boolean }>(), { size: 20 });
const paths: Record<string, string> = {
  sun: "M17 12a5 5 0 1 1-10 0 5 5 0 0 1 10 0 M12 2v2 M12 20v2 M2 12h2 M20 12h2 M5 5l1.5 1.5 M17.5 17.5 19 19 M5 19l1.5-1.5 M17.5 6.5 19 5",
  moon: "M20.8 14.1A9 9 0 0 1 9.9 3.2a9 9 0 1 0 10.9 10.9Z",
  grid: "M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z",
  home: "M3 10.5 12 3l9 7.5 M5 9v10a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1V9 M10 20v-6h4v6",
  dashboard: "M5 4h14a1 1 0 0 1 1 1v14a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z M8 16v-3 M12 16V8 M16 16v-5",
  compass: "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z M15.5 8.5l-2 5-5 2 2-5z",
  clipboard: "M8 5H6a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2h-2 M9 3h6a1 1 0 0 1 1 1v2a1 1 0 0 1-1 1H9a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z M8 12h8 M8 16h5",
  layers: "M3 8l9-5 9 5-9 5z M3 12l9 5 9-5 M3 16l9 5 9-5",
  qr: "M4 4h5v5H4z M15 4h5v5h-5z M4 15h5v5H4z M4 12h2 M12 4v2 M12 9v3h3 M20 12h-2 M12 15v5h3 M16 15h4v5h-2",
  user: "M16 8a4 4 0 1 1-8 0 4 4 0 0 1 8 0z M5 20v-1a5 5 0 0 1 5-5h4a5 5 0 0 1 5 5v1",
  book: "M12 6v14 M12 6c-2-2-5-2.5-9-2v14c4-.5 7 0 9 2 2-2 5-2.5 9-2V4c-4-.5-7 0-9 2z",
  classroom: "M3 3h18v13H3z M8 21l4-5 4 5 M7 7h10 M7 11h5",
  sport: "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z M3 12h18 M12 3v18 M5 6.4a7 7 0 0 1 0 11.2 M19 6.4a7 7 0 0 0 0 11.2",
  calendar: "M4 5h16v16H4z M8 3v4 M16 3v4 M4 10h16 M8 14h2 M14 14h2 M8 17h2",
  settings: "M4 7h16 M4 17h16 M8 4v6 M16 14v6",
  search: "M21 21l-5-5 M18 10a8 8 0 1 1-16 0 8 8 0 0 1 16 0",
  arrow: "M5 12h14 M13 6l6 6-6 6",
  back: "M19 12H5 M11 6l-6 6 6 6",
  chevron: "M9 5l7 7-7 7",
  location:
    "M20 10c0 6-8 12-8 12S4 16 4 10a8 8 0 1 1 16 0 M15 10a3 3 0 1 1-6 0 3 3 0 0 1 6 0",
  clock: "M22 12a10 10 0 1 1-20 0 10 10 0 0 1 20 0 M12 6v6l4 2",
  users:
    "M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2 M13 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0 M17 3a4 4 0 0 1 0 8 M22 21v-2a4 4 0 0 0-3-4",
  check: "M5 12l4 4L20 5",
  info: "M22 12a10 10 0 1 1-20 0 10 10 0 0 1 20 0 M12 11v6 M12 7h.01",
  close: "M6 6l12 12 M18 6L6 18",
  plus: "M12 5v14 M5 12h14",
  star: "M12 2.8l2.86 5.8 6.4.93-4.63 4.51 1.09 6.37L12 17.4l-5.72 3.01 1.09-6.37-4.63-4.51 6.4-.93z",
  refresh: "M20 11a8 8 0 1 0-2 6M20 4v7h-7",
  photo: "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z M3 17l5-5 4 4 4-6 5 6 M10 8a1.5 1.5 0 1 1-3 0 1.5 1.5 0 1 1 3 0",
  seat: "M6 13V6a2 2 0 0 1 2-2h8a2 2 0 0 1 2 2v7M4 11v6h16v-6M4 14h16M7 17v3M17 17v3",
  shield: "M12 2l9 4v6c0 6-9 10-9 10S3 18 3 12V6z M8 12l3 3 5-6",
  filter: "M4 5h16 M7 12h10 M10 19h4",
  card: "M2 5h20v14H2z M2 9h20 M6 15h4",
  upload: "M12 16V4 M7 9l5-5 5 5 M4 15v4a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-4",
  download: "M12 4v12 M7 11l5 5 5-5 M4 15v4a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-4",
  printer: "M7 8V4h10v4 M7 17H5a2 2 0 0 1-2-2v-5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v5a2 2 0 0 1-2 2h-2 M7 14h10v7H7z M17 11h1",
  headphones: "M4 13v-2a8 8 0 0 1 16 0v2 M4 12h2a2 2 0 0 1 2 2v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4a2 2 0 0 1 1-2z M20 12h-2a2 2 0 0 0-2 2v4a2 2 0 0 0 2 2h1a2 2 0 0 0 2-2v-4a2 2 0 0 0-1-2z",
  wrench: "M14 6a5 5 0 0 1 5-2.8l-3.2 3.2.8 2.6 2.6.8 2.8-2.8a5 5 0 0 1-6 5.9l-7.8 7.8a2 2 0 0 1-2.8-2.8l7.8-7.8A5 5 0 0 1 14 6z",
};
</script>

<template>
  <svg
    :width="size"
    :height="size"
    viewBox="0 0 24 24"
    :fill="filled ? 'currentColor' : 'none'"
    stroke="currentColor"
    stroke-width="1.6"
    stroke-linecap="round"
    stroke-linejoin="round"
    focusable="false"
    aria-hidden="true"
  >
    <path :d="paths[name] || paths.grid" />
  </svg>
</template>
