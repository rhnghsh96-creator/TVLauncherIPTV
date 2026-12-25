/* The page's few fixed parts; the screens are drawn into #app by app.js. */
document.getElementById('stage').innerHTML = `
<div id="app"></div>
<div id="player" class="hidden">
  <video id="video" preload="auto"></video>
  <div id="osd" class="osd">
    <div class="osd-top">
      <div class="osd-title-row"><span id="osdKind" class="osd-kind"></span><div id="osdTitle"></div></div>
      <div id="osdSub"></div>
      <div id="osdClock" class="osd-clock"></div>
    </div>
    <div class="osd-bottom">
      <div class="glassbar">
        <div id="osdNow" class="osd-now"></div>
        <div id="osdNext" class="osd-next"></div>
        <div class="bar"><div id="osdFill"></div><div id="osdThumb"></div><div id="osdJump" class="osd-jump"></div><div id="osdHover" class="osd-hover"></div></div>
        <div id="osdKeys" class="osd-keys"></div>
        <div class="osd-times"><span id="osdPos"></span><span id="osdHelp"></span><span id="osdDur"></span></div>
      </div>
    </div>
  </div>
  <div id="ppanel" class="ppanel hidden"></div>
  <div id="psheet" class="ppanel psheet hidden"></div>
  <div id="pcapsule" class="pcapsule hidden"></div>
  <div id="pstill" class="pstill hidden"></div>
  <div id="psubs" class="psubs"></div>
  <div id="pskip" class="pskip hidden"></div>
  <div id="spinner" class="spinner hidden"></div>
  <div id="pmsg" class="pmsg hidden"></div>
</div>
<div id="toast" class="toast"></div>
`;
