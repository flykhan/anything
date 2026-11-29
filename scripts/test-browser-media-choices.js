'use strict';
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const vm = require('node:vm');

const inspect = new vm.Script(readFileSync(process.argv[2], 'utf8'));
const root = tag('HTML', {}, null);
let checks = 0;
function tag(tagName, props = {}, parentElement = root, style = {}) {
    return { tagName, parentElement, style,
        getBoundingClientRect() { return { width: props.size ?? 240, height: props.size ?? 140 }; },
        getAttribute(attr) { return props[attr] ?? null; },
        hasAttribute(attr) { return Object.hasOwn(props, attr); },
        mediaKeys: props.mediaKeys ?? null,
        srcObject: props.srcObject ?? null,
        currentSrc: props.currentSrc ?? '', paused: props.paused ?? true,
        ended: props.ended ?? false, readyState: props.readyState ?? 0,
        get contentDocument() { throw new Error('Inspect must not cross into frames'); }
    };
}
function evaluate(nodes, overrides = {}) {
    let index = 0;
    const window = {};
    window.top = overrides.frame ? {} : window;
    const forbidden = () => { throw new Error('Would access network or credentials'); };
    const document = {
        documentElement: root, baseURI: 'https://page.example.com/lesson/',
        get cookie() { return forbidden(); },
        createTreeWalker(parent, show) {
            assert.equal(parent, root);
            assert.equal(show, 1);
            return { currentNode: parent, nextNode() { return nodes[index++] || null; } };
        }
    };
    const data = inspect.runInNewContext({
        window, document, URL, location: { protocol: overrides.protocol || 'https:' },
        getComputedStyle: n => n.style,
        fetch: forbidden, XMLHttpRequest: forbidden, localStorage: new Proxy({}, {get: forbidden}),
    }, { timeout: 750 });
    return JSON.parse(JSON.stringify(data));
}
function check(actual, expected) { assert.deepEqual(actual, expected); ++checks; }

const video = tag('VIDEO');
const direct = tag('VIDEO', {src: '/single.mp4'});
const publicLink = tag('A', {href: 'https://cdn.example.net/new.mov', download: '', 'data-resolution': 'Full HD'});
check(evaluate([
    video, tag('SOURCE',{src:'high.mp4',type:'video/mp4','data-quality':'1080p'}, video),
    tag('SOURCE',{src:'low.webm',type:'video/webm', label:'720p'}, video),
    direct, tag('SOURCE',{src:'ignored.webm'}, direct), publicLink
]), [
    ['https://page.example.com/lesson/high.mp4', 'video/mp4', '1080p'],
    ['https://page.example.com/lesson/low.webm', 'video/webm', '720p'],
    ['https://page.example.com/single.mp4', '', ''],
    ['https://cdn.example.net/new.mov', '', 'Full HD']
]);
const hidden = tag('DIV',{hidden:''});
const concealed = tag('VIDEO',{},hidden);
check(evaluate([hidden, concealed, tag('SOURCE',{src:'invisible.webm'},concealed),
    tag('A',{href:'hidden.mp4',download:''},root,{opacity:'0'}),
    tag('A',{href:'collapsed.mp4',download:'',size:0}),
    tag('A',{href:'aria.mp4',download:'','aria-hidden':'true'}),
    tag('A',{href:'not-offered.mp4'}), tag('IFRAME'), tag('SCRIPT')]), []);
check(evaluate([tag('VIDEO',{src:'private.mp4',crossorigin:'use-credentials'}), tag('VIDEO',{src:'encrypted.mp4',mediaKeys:{}}),
    tag('VIDEO',{src:'active.mp4',srcObject:{}}),tag('SOURCE',{src:'hidden.mp4',hidden:''},video),
    tag('SOURCE',{src:'manifest.m3u8'},video),tag('SOURCE',{src:'manifest.mpd'},video),
    tag('SOURCE',{src:'blob:https://page.example.com/asset.mp4'},video),
    tag('SOURCE',{src:'https://cdn.example.net:8443/movie.mp4'},video),
    tag('SOURCE',{src:'https://name:pass@cdn.example.net/movie.mp4'},video),
    tag('SOURCE',{src:'http://cdn.example.net/movie.mp4'},video),
    tag('SOURCE',{src:'token.mp4?token=foo'},video),tag('SOURCE',{src:'segment.mp4#offset'},video)]), []);
check(evaluate([publicLink], {frame:true}), []);
check(evaluate([publicLink], {protocol:'http:'}), []);
check(evaluate(Array.from({length:40},(_,n)=>tag('VIDEO',{src:'clip'+n+'.mp4'}))).length,16);
check(evaluate([...Array.from({length:2048},()=>tag('DIV')),publicLink]),[]);
check(evaluate([tag('VIDEO',{src:'x'.repeat(2050)+'.mp4'}),tag('VIDEO',{src:'/x.mp4','data-quality':'a'.repeat(41)})]),
      [['https://page.example.com/x.mp4','','']]);
const playing = tag('VIDEO',{currentSrc:'https://page.example.com/lesson/playing.mp4',paused:false,readyState:4});
const optOut = tag('VIDEO',{src:'private.mp4',controlslist:'nofullscreen NODOWNLOAD'});
const missingDeclaration = tag('VIDEO',{currentSrc:'https://page.example.com/lesson/undeclared.mp4',paused:false,readyState:4});
check(evaluate([direct,playing,tag('SOURCE',{src:'not-selected.webm'},playing),
    tag('SOURCE',{src:'playing.mp4'},playing),optOut,missingDeclaration,
    tag('VIDEO',{controlslist:'nodownload',src:'not-allowed.webm'}),
    tag('VIDEO',{crossorigin:'Use-Credentials',src:'credentials.webm'})]), [
    ['https://page.example.com/lesson/playing.mp4','',''],
    ['https://page.example.com/single.mp4','',''],
    ['https://page.example.com/lesson/not-selected.webm','','']
]);
check(evaluate([...Array.from({length:35},(_,i)=>tag('VIDEO',{src:'earlier'+i+'.mp4'})),
    playing,tag('SOURCE',{src:'playing.mp4'},playing)])[0][0],
    'https://page.example.com/lesson/playing.mp4');
console.log('PASS '+checks+' bounded top-document fixture checks (no network or Android WebView)');
