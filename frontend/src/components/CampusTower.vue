<template>
  <div class="campus-tower" aria-hidden="true">
    <svg viewBox="0 0 200 240" xmlns="http://www.w3.org/2000/svg" fill="none"
      stroke="var(--ink)" stroke-width="1" stroke-linejoin="round" stroke-linecap="round">
      <defs>
        <linearGradient id="zzu-mist" x2="0" y2="1">
          <stop stop-color="var(--ink)" stop-opacity=".14"/>
          <stop offset="1" stop-color="var(--ink)" stop-opacity="0"/>
        </linearGradient>
        <pattern id="zzu-hatch" width="4" height="4" patternUnits="userSpaceOnUse">
          <path d="M0 4 4 0" stroke="var(--ink)" stroke-width=".55" opacity=".52"/>
        </pattern>
        <g id="zzu-grove">
          <path fill="var(--paper)" d="M-14 0q-9-9-4-16-6-8 1-15-1-6 5-7-2-9 6-11 5-10 12-2 9-1 8 10 7 1 5 10 9 8 1 16 4 9-5 15"/>
          <path d="M1 12 0-33m0 27-11-15m11 8 13-14M0-22l-7-9m7 11 6-15m-13 20-7-2m22-5 1-6"/>
          <path d="M-17-14q-3-6 1-11m4-9q-2-5 4-9m9-3q6-4 9 4m5 16 1 5" opacity=".6"/>
        </g>
      </defs>
      <path d="M29 172V119a71 71 0 0 1 142 0v53" stroke="none" fill="url(#zzu-mist)"/>
      <path d="M30 111a71 71 0 0 1 140 0" opacity=".32"/>
      <g stroke="var(--gold)">
        <circle class="sun" cx="141" cy="88" r="10" fill="var(--gold)" fill-opacity=".22"/>
        <g class="night">
          <path d="M143 77a11 11 0 1 0 9 17 11 11 0 0 1-9-17Z" fill="var(--gold)" fill-opacity=".28"/>
          <path d="M58 83v6m-3-3h6m68-21v4m-2-2h4m30 44v4m-2-2h4"/>
        </g>
      </g>
      <path d="M36 105q5-2 9 3 2-5 8-6m-2 14q3-1 6 2 2-4 6-4" opacity=".85"/>
      <path d="M19 130h44m-31-4h18m78-18h28m-25 13h53m-36-4h18" opacity=".38"/>
      <g opacity=".48">
        <path d="M15 189v-30l52-14 14 4m36-3 12-5 56 15v34M67 145v42"/>
        <path v-for="i in 3" :key="i" :transform="`translate(0 ${10*i})`" d="M16 159l51-14m62-4 55 15"/>
        <path d="M24 157v30m10-33v33m11-36v36m11-39v39m82-43v45m11-42v42m11-39v39m11-36v36"/>
      </g>
      <g fill="var(--paper)">
        <defs>
          <pattern id="zzu-brick" width="8" height="5" patternUnits="userSpaceOnUse" patternTransform="skewY(-6)">
            <path d="M0 0h8M0 2.5h8M2 0v2.5M6 2.5V5" stroke="#bf7960" stroke-width=".45" opacity=".58"/>
          </pattern>
        </defs>
        <path d="M79 195V44l29-8 14 8v151Z"/>
        <path d="M79 195V70l29-6 14 6v125Z" fill="#b6654e" fill-opacity=".23"/>
        <path d="M79 195V70l29-6v131Z" fill="url(#zzu-brick)" stroke="none"/>
        <path d="M108 64l14 6v125h-14Z" fill="url(#zzu-hatch)"/>
        <path d="M77 43l31-9 16 9v3l-16-9-31 9ZM79 49l29-8 14 8M108 37v27"/>
        <path d="M82 48v21m23-27v23m6-22v22m8-17v21M79 70l29-6 14 6v3l-14-6-29 6Z"/>
        <g transform="translate(93.5 46) skewY(-14)" stroke="var(--gold)" stroke-width=".85">
          <path d="M-11 1h22M0 1v3m-2 2a2 2 0 0 1 4 0"/>
          <path d="M-7 17C-4 14-7 6 0 6s4 8 7 11Z" fill="var(--gold)" fill-opacity=".28"/>
          <path d="M-4 9h8m-9 6H5m-6 2v1h2v-1"/>
        </g>
        <path d="M82 74v97m23-102v101m8-96v96m5-94v95" opacity=".65"/>
        <g transform="translate(93.5 94) skewY(-6)" fill="var(--gold)" stroke="none"
          text-anchor="middle" font-family="KaiTi, STKaiti, serif" font-size="14" font-weight="bold">
          <text v-for="(char,i) in '求是担当'" :key="char" x="0" :y="i*19">{{ char }}</text>
        </g>
        <path d="M75 195v-22l33-3 18 3v22Zm33-24v24"/>
        <path d="M83 195v-17l17-1v18m-14 0v-14l11-1v15m-5-14v14M81 176l21-1"/>
        <path d="M70 198h61m-65 3h69m-73 3h77"/>
      </g>
      <g stroke-opacity=".72">
        <use href="#zzu-grove" transform="translate(66 183) scale(.62 .83)"/>
        <use href="#zzu-grove" transform="translate(135 184) scale(-.63 .78)"/>
        <use href="#zzu-grove" transform="translate(42 186) scale(.92 1.13)"/>
        <use href="#zzu-grove" transform="translate(158 186) scale(-.92 1.18)"/>
        <use href="#zzu-grove" transform="translate(20 191) scale(.54 .62)"/>
        <use href="#zzu-grove" transform="translate(179 191) scale(-.55 .64)"/>
      </g>
      <path d="M9 199h55m73 0h54m-168 5h34m88 0h30M43 210h87m7 0h12m-82 6h45" opacity=".5"/>
    </svg>
  </div>
</template>

<style scoped>
.campus-tower {
  --paper: #151a16;
  --ink: #8ca68e;
  --gold: #d0bd8e;
  flex: 1 1 0;
  min-height: 0;
  position: relative;
  clip-path: inset(0 -15px);
  pointer-events: none;
  container-type: size;
}
.campus-tower svg {
  position: absolute;
  left: 50%;
  top: 55%;
  transform: translate(-50%, -50%);
  width: 150%;
  height: 110%;
  max-height: 396px;
}
.sun { display: none; }
:root[data-theme="light"] .campus-tower {
  --paper: #ffffff;
  --ink: #607e68;
  --gold: #ac793d;
}
:root[data-theme="light"] .sun { display: block; }
:root[data-theme="light"] .night { display: none; }
@container (max-height: 112px) {
  .campus-tower svg { display: none; }
}
@media (max-width: 1000px), print {
  .campus-tower { display: none; }
}
</style>
