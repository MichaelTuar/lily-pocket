// Lily's avatar renderer.
//
// This runs inside a WebView with no network access: every script is vendored under
// assets/avatar/lib and the model is streamed from app-private storage by a WebViewAssetLoader
// path handler. The page therefore never needs INTERNET.
//
// The VRM is driven from Kotlin with one bit of state — "is Lily speaking right now" —
// plus a head/eye idle animation. Lip-sync shapes exist in this model (A/I/U/E/O), so the
// mouth is animated by cycling visemes while speech is active. Timing comes from a
// syllable clock rather than the audio samples, because Android TTS renders in another
// process and never hands us the PCM. It is close enough to read as talking, and it stops
// the instant the engine reports the last utterance done.

import * as THREE from 'three';
import { GLTFLoader } from './lib/jsm/loaders/GLTFLoader.js';
import { VRMLoaderPlugin, VRMUtils } from './lib/three-vrm.module.js';

const MODEL_URL = new URL('/avatar/model.vrm', location.origin).href;
const MAX_TEXTURE = 1024;
let shrunkTextures = 0;

// Texture budget, applied at the decode step rather than by walking materials.
//
// The source VRM carries 4096x4096 images; three-vrm stores its maps behind accessors, so
// a material sweep misses them. Wrapping createImageBitmap catches every image the glTF
// loader decodes, whatever material it ends up on, and keeps GPU memory bounded on a phone.
(function capDecodedTextures() {
  if (typeof window.createImageBitmap !== 'function') return;
  const original = window.createImageBitmap.bind(window);

  window.createImageBitmap = function (source, options) {
    return original(source, options).then((bitmap) => {
      const w = bitmap.width || 0;
      const h = bitmap.height || 0;
      if (Math.max(w, h) <= MAX_TEXTURE) return bitmap;
      try {
        const scale = MAX_TEXTURE / Math.max(w, h);
        const canvas = document.createElement('canvas');
        canvas.width = Math.max(1, Math.round(w * scale));
        canvas.height = Math.max(1, Math.round(h * scale));
        canvas.getContext('2d').drawImage(bitmap, 0, 0, canvas.width, canvas.height);
        if (typeof bitmap.close === 'function') bitmap.close();
        shrunkTextures++;
        // The bitmap is already oriented, so ask for no further flip.
        return original(canvas, { imageOrientation: 'none' });
      } catch (e) {
        return bitmap;
      }
    });
  };
})();

const bridge = window.Android || null;
const log = (m) => { try { bridge && bridge.log(String(m)); } catch (e) { /* page is going away */ } };
const sendReady = (p) => { try { bridge && bridge.ready(JSON.stringify(p)); } catch (e) {} };
const sendFailed = (m) => { try { bridge && bridge.failed(String(m)); } catch (e) {} };

const msgEl = document.getElementById('msg');
const setNote = (text) => {
  if (!msgEl) return;
  msgEl.textContent = text;
  msgEl.classList.toggle('gone', !text);
};

// Kotlin calls these before the model has finished loading, so the object exists from the
// first line of the module. Everything is buffered in plain variables until render starts.
let speaking = false;
let startedAt = 0;
let vrm = null;
let renderer = null;
let camera = null;
const scene = new THREE.Scene();

// Expression state. Keys are canonical visemes, values 0..1.
const VISEMES = ['aa', 'ih', 'ou', 'ee', 'oh'];
const weights = { aa: 0, ih: 0, ou: 0, ee: 0, oh: 0 };
const targets = { aa: 0, ih: 0, ou: 0, ee: 0, oh: 0 };
const exprNames = { aa: null, ih: null, ou: null, ee: null, oh: null, blink: null };

// Mood expressions — the face's emotional baseline plus reactions. Mapped in onLoaded
// against whatever this VRM actually ships; a mood it lacks is simply skipped.
const MOODS = ['neutral', 'happy', 'relaxed', 'sad', 'angry', 'surprised'];
const moodNames = { neutral: null, happy: null, relaxed: null, sad: null, angry: null, surprised: null };
let currentMood = 'relaxed'; // baseline: warm and at ease
let moodWeight = 0.4;        // how strongly the mood reads (0..1)

// ---- pose system -------------------------------------------------------------
//
// Ported from the desktop's pose rig (lily-desktop pet.js), minimal subset:
// Stand, Sit, Think. The mechanism is the desktop's, unchanged where it matters —
// a rest-pose capture from whatever VRM is loaded, avatar-space IK (analytic
// two-bone arms, aimed segments), per-pose quaternion snapshots, and a slow
// weight cross-fade (~1.6 s) so she settles into a pose the way a person does.
// Deliberately NOT ported: floor/lying poses (they need camera refits a small
// screen doesn't have room for) and Free-Spirit drift (the head/chest idle below
// stays her ambient life). Everything is defensive: if the rig fails to build on
// an unusual model, poseRig stays null and she behaves exactly as before.

const POSE_PARENT = {
  hips: null,
  spine: 'hips', chest: 'spine', upperChest: 'chest', neck: 'upperChest', head: 'neck',
  leftShoulder: 'upperChest', rightShoulder: 'upperChest',
  leftUpperArm: 'leftShoulder', leftLowerArm: 'leftUpperArm', leftHand: 'leftLowerArm',
  rightUpperArm: 'rightShoulder', rightLowerArm: 'rightUpperArm', rightHand: 'rightLowerArm',
  leftUpperLeg: 'hips', leftLowerLeg: 'leftUpperLeg', leftFoot: 'leftLowerLeg', leftToes: 'leftFoot',
  rightUpperLeg: 'hips', rightLowerLeg: 'rightUpperLeg', rightFoot: 'rightLowerLeg', rightToes: 'rightFoot',
};
const POSE_BONE_NAMES = [
  'hips', 'spine', 'chest', 'upperChest', 'neck', 'head',
  'leftShoulder', 'leftUpperArm', 'leftLowerArm', 'leftHand',
  'rightShoulder', 'rightUpperArm', 'rightLowerArm', 'rightHand',
  'leftUpperLeg', 'leftLowerLeg', 'leftFoot', 'leftToes',
  'rightUpperLeg', 'rightLowerLeg', 'rightFoot', 'rightToes',
];
// Fingers ride along when the model has them (Think curls the hands); a VRM
// without finger bones simply skips every finger reference.
const POSE_FINGER_NAMES = [];
for (const side of ['left', 'right']) {
  for (const finger of ['Index', 'Middle', 'Ring', 'Little']) {
    for (const part of ['Proximal', 'Intermediate', 'Distal']) POSE_FINGER_NAMES.push(side + finger + part);
  }
  for (const part of ['ThumbMetacarpal', 'ThumbProximal', 'ThumbDistal']) POSE_FINGER_NAMES.push(side + part);
}
const POSE_KEYS = ['stand', 'sit', 'think', 'lounge', 'seiza', 'casuallean'];
const POSE_ALIASES = {
  stand: 'stand', standing: 'stand', idle: 'stand',
  sit: 'sit', sitting: 'sit', seated: 'sit', chair: 'sit',
  think: 'think', thinking: 'think',
  lounge: 'lounge', lounging: 'lounge', lie: 'lounge', lying: 'lounge', propped: 'lounge',
  seiza: 'seiza', kneel: 'seiza', kneeling: 'seiza', floorsit: 'seiza',
  casuallean: 'casuallean', lean: 'casuallean', casual: 'casuallean', contrapposto: 'casuallean',
};
function canonicalPose(name) {
  const key = String(name || 'stand').toLowerCase().trim().replace(/[\s_-]+/g, '');
  return POSE_ALIASES[key] || 'stand';
}

let poseRig = null;
let poseTarget = 'stand';
const poseWeights = { stand: 1, sit: 0, think: 0, lounge: 0, seiza: 0, casuallean: 0 };
// Per-pose camera framing, measured from the posed skeleton at build time: how
// much her head sits below the standing head, and a zoom factor. placeCamera
// blends these by pose weight, so a seated Lily stays centered instead of
// floating under a standing frame.
const poseCamY = { stand: 0, sit: 0, think: 0, lounge: 0, seiza: 0, casuallean: 0 };
const poseCamDist = { stand: 1, sit: 1, think: 1, lounge: 1, seiza: 1, casuallean: 1 };
// Absolute per-pose camera ({x, y, dist} in world space) for poses the simple
// offset can't frame: lounge stretches toward AND away from the camera, so it
// gets the desktop's projection solver instead. null = use the default frame.
const poseCamAbs = { lounge: null };
let baseSceneYaw = 0; // the scene's base yaw (includes the VRM0 flip), captured at load

function qFromTo(from, to) {
  return new THREE.Quaternion().setFromUnitVectors(from, to);
}

function quatAxis(axis, angle) {
  return new THREE.Quaternion().setFromAxisAngle(axis, angle);
}

// Local rotation written in avatar-space axes: pitch leans forward (+),
// yaw turns toward her left (+), roll tilts her toward her right (+).
function avatarEulerQuat(rig, pitch, yaw, roll) {
  const qy = quatAxis(rig.av(0, 1, 0), yaw || 0);
  const qp = quatAxis(rig.av(1, 0, 0), pitch || 0);
  const qr = quatAxis(rig.av(0, 0, 1), roll || 0);
  return qy.multiply(qp).multiply(qr);
}

function setPoseEuler(st, rig, boneName, pitch, yaw, roll) {
  if (!rig.bones[boneName]) return;
  st.quats[boneName] = avatarEulerQuat(rig, pitch, yaw, roll);
}

/** Forward kinematics for a pose snapshot: cumulative Q (world) and P (rig-space) per bone. */
function poseKinematics(rig, st) {
  const Q = {};
  const P = {};
  for (const name of POSE_BONE_NAMES) {
    if (!rig.bones[name]) continue;
    const parent = rig.parentOf(name);
    const q = st.quats[name] || rig.restQuat[name];
    const pq = parent ? Q[parent] : null;
    const pp = parent ? P[parent] : null;
    Q[name] = pq ? pq.clone().multiply(q) : q.clone();
    const p = rig.restPos[name].clone();
    if (name === 'hips') p.add(st.hipsOffset.clone().applyQuaternion(rig.invRigQ));
    if (pq && pp) p.applyQuaternion(pq).add(pp);
    P[name] = p;
  }
  return { Q, P };
}

// Set a bone so the segment bone -> child points along dirAvatar (avatar coords).
function poseAim(st, rig, boneName, childName, dirAvatar, kin) {
  if (!rig.bones[boneName] || !rig.bones[childName]) return;
  const k = kin || poseKinematics(rig, st);
  const parent = rig.parentOf(boneName);
  const Qp = parent ? k.Q[parent] : new THREE.Quaternion();
  const restDir = rig.restPos[childName].clone().normalize();
  const desired = rig.av(dirAvatar.x, dirAvatar.y, dirAvatar.z).normalize();
  desired.applyQuaternion(Qp.clone().invert());
  st.quats[boneName] = qFromTo(restDir, desired);
}

// Analytic two-bone IK for an arm. target is an avatar-space point, pole a
// direction hint for where the elbow should point. opts.handDir points the
// fingers; opts.handTwist rolls the hand about the finger axis.
function poseIkArm(st, rig, side, target, pole, opts = {}) {
  const upper = side + 'UpperArm';
  const lower = side + 'LowerArm';
  const hand = side + 'Hand';
  if (!rig.bones[upper] || !rig.bones[lower] || !rig.bones[hand]) return;
  const k = poseKinematics(rig, st);
  const parent = rig.parentOf(upper);
  const Qp = parent ? k.Q[parent] : new THREE.Quaternion();
  const S = k.P[upper].clone();
  const L1 = rig.restPos[lower].length();
  const L2 = rig.restPos[hand].length();
  const T = rig.av(target.x, target.y, target.z);
  const toT = T.clone().sub(S);
  const rawD = toT.length();
  if (rawD < 1e-5) return;
  const u = toT.clone().multiplyScalar(1 / rawD);
  const d = Math.max(Math.abs(L1 - L2) + 0.02, Math.min((L1 + L2) * 0.985, rawD));
  const cosA = Math.max(-1, Math.min(1, (L1 * L1 + d * d - L2 * L2) / (2 * L1 * d)));
  const sinA = Math.sqrt(Math.max(0, 1 - cosA * cosA));
  const poleRig = rig.av(pole.x, pole.y, pole.z);
  const b = poleRig.clone().sub(u.clone().multiplyScalar(poleRig.dot(u)));
  if (b.lengthSq() < 1e-8) {
    b.crossVectors(u, rig.av(0, 1, 0));
    if (b.lengthSq() < 1e-8) b.set(1, 0, 0);
  }
  b.normalize();
  const E = S.clone().addScaledVector(u, L1 * cosA).addScaledVector(b, L1 * sinA);
  const Tc = S.clone().addScaledVector(u, d);
  const upperDir = E.clone().sub(S).normalize();
  const lowerDir = Tc.clone().sub(E).normalize();

  const restUpper = rig.restPos[lower].clone().normalize();
  const restLower = rig.restPos[hand].clone().normalize();
  st.quats[upper] = qFromTo(restUpper, upperDir.clone().applyQuaternion(Qp.clone().invert()));
  const Qup = Qp.clone().multiply(st.quats[upper]);
  st.quats[lower] = qFromTo(restLower, lowerDir.clone().applyQuaternion(Qup.clone().invert()));
  const Qlow = Qup.clone().multiply(st.quats[lower]);

  if (opts.handDir) {
    const restFinger = rig.restFinger[side] || rig.restPos[hand].clone().normalize();
    const want = rig.av(opts.handDir.x, opts.handDir.y, opts.handDir.z).normalize();
    const q = qFromTo(restFinger, want.applyQuaternion(Qlow.clone().invert()));
    if (opts.handTwist) q.multiply(quatAxis(restFinger, opts.handTwist));
    st.quats[hand] = q;
  } else if (opts.handQuat) {
    st.quats[hand] = opts.handQuat.clone();
  } else {
    st.quats[hand] = rig.restQuat[hand].clone();
  }
  return { elbow: rig.toAvatar(E), wrist: rig.toAvatar(Tc), reached: rawD <= (L1 + L2) * 0.985 };
}

// Point the toes/feet (bone -> toes) along dirAvatar; ignored if no toe bone.
function poseFoot(st, rig, side, dirAvatar) {
  const foot = side + 'Foot';
  const toes = side + 'Toes';
  if (rig.bones[foot] && rig.bones[toes]) {
    poseAim(st, rig, foot, toes, dirAvatar);
  }
}

// Curl the four fingers (and optionally the thumb) toward the palm. curl ~0.5
// is a relaxed hand, ~1 is a soft fist. Left/right use mirrored curl axes.
function poseCurlFingers(st, rig, side, curl, thumbCurl = 0) {
  const sign = side === 'left' ? -1 : 1;
  const axis = rig.av(0, 0, sign);
  const set = (name, angle) => {
    const full = side + name;
    if (rig.bones[full]) st.quats[full] = quatAxis(axis, angle * curl);
  };
  for (const finger of ['Index', 'Middle', 'Ring', 'Little']) {
    set(finger + 'Proximal', 0.80);
    set(finger + 'Intermediate', 1.00);
    set(finger + 'Distal', 0.50);
  }
  if (thumbCurl) {
    const taxis = rig.av(side === 'left' ? 1 : -1, 0, 0);
    for (const part of ['ThumbMetacarpal', 'ThumbProximal', 'ThumbDistal']) {
      const full = side + part;
      if (rig.bones[full]) st.quats[full] = quatAxis(taxis, 0.45 * thumbCurl);
    }
  }
}

function legHeight(rig) {
  if (rig.restGlobal.leftUpperLeg) {
    const y = rig.toAvatar(rig.restGlobal.leftUpperLeg).y;
    if (y > 0.1) return y;
  }
  return 0.964 * rig.bodyScale;
}

function buildPose(rig, fn) {
  const st = { quats: {}, hipsOffset: new THREE.Vector3(), camera: null };
  for (const name of Object.keys(rig.bones)) st.quats[name] = rig.restQuat[name].clone();
  fn(st, rig);
  return st;
}

// --- Chair sit: hips low, thighs level, shins down, hands resting toward knees.
function poseChairSit(st, rig) {
  st.hipsOffset.set(0, -0.34 * rig.bodyScale, 0);
  const armDirs = {
    left: [new THREE.Vector3(0.069, -0.188, 0.074), new THREE.Vector3(-0.07, -0.155, 0.11)],
    right: [new THREE.Vector3(-0.069, -0.188, 0.074), new THREE.Vector3(0.07, -0.155, 0.11)],
  };
  for (const side of ['left', 'right']) {
    poseAim(st, rig, side + 'UpperArm', side + 'LowerArm', armDirs[side][0]);
    poseAim(st, rig, side + 'LowerArm', side + 'Hand', armDirs[side][1]);
  }
  const hipAngle = THREE.MathUtils.degToRad(82);
  const thigh = new THREE.Vector3(0, -Math.cos(hipAngle), Math.sin(hipAngle));
  const shin = new THREE.Vector3(0, -1, 0);
  for (const side of ['left', 'right']) {
    poseAim(st, rig, side + 'UpperLeg', side + 'LowerLeg', thigh);
    poseAim(st, rig, side + 'LowerLeg', side + 'Foot', shin);
  }
}

// --- Thinking: right hand at the chin, left cradling the elbow, head tilted.
function poseThink(st, rig) {
  const s = legHeight(rig) / 0.964;
  st.hipsOffset.set(0.012 * s, -0.006 * s, 0);
  setPoseEuler(st, rig, 'spine', 0.035, -0.05, 0.015);
  setPoseEuler(st, rig, 'chest', 0.03, -0.04, 0.02);
  setPoseEuler(st, rig, 'upperChest', 0.015, 0, 0);
  setPoseEuler(st, rig, 'neck', 0.03, 0.04, 0.05);
  setPoseEuler(st, rig, 'head', 0.07, 0.08, 0.17);

  // Right hand up near her chin (placed relative to the posed head so other
  // body shapes / heights work too).
  const k0 = poseKinematics(rig, st);
  const headP = k0.P.head ? rig.toAvatar(k0.P.head) : new THREE.Vector3(0, 1.53 * s, 0.01 * s);
  const wrist = headP.clone().add(new THREE.Vector3(-0.07 * s, -0.15 * s, 0.115 * s));
  const rightIk = poseIkArm(st, rig, 'right', wrist, new THREE.Vector3(-0.30, -1, 0.0), {
    handDir: new THREE.Vector3(0.62, 0.72, -0.15),
  });
  // Left hand cradles the right elbow.
  const elbow = rightIk ? rightIk.elbow : new THREE.Vector3(-0.14, 1.20, 0.05);
  const target = elbow.clone().add(new THREE.Vector3(0.02 * s, -0.015 * s, 0.04 * s));
  poseIkArm(st, rig, 'left', target, new THREE.Vector3(0.35, -1, 0.30), {
    handDir: new THREE.Vector3(-0.65, 0.60, 0.20),
  });
  poseCurlFingers(st, rig, 'right', 0.95, 0.5);
  poseCurlFingers(st, rig, 'left', 0.45, 0.2);
}

// --- Lounging: propped up on her elbows, chin in her hands, legs kicked up in
// a relaxed V behind her, head turned back toward the viewer. Ported from the
// desktop unchanged — every helper it needs (legHeight, poseAim, poseIkArm,
// poseFoot) is rig-relative, so it adapts to whatever VRM is loaded.
function poseLounge(st, rig) {
  const hipJointY = legHeight(rig);
  const scale = hipJointY / 0.964;
  // Pelvis low to the floor, body pitched forward to lie on her tummy, chest
  // propped up, rotated a little so her body and raised legs read from the
  // front instead of hiding directly behind her head. Head turned back toward
  // the viewer.
  setPoseEuler(st, rig, 'hips', Math.PI / 2, 0.42, 0);
  setPoseEuler(st, rig, 'spine', -0.20, 0, 0);
  setPoseEuler(st, rig, 'chest', -0.25, 0, 0);
  setPoseEuler(st, rig, 'upperChest', -0.14, -0.08, 0);
  setPoseEuler(st, rig, 'neck', -0.45, -0.16, 0);
  setPoseEuler(st, rig, 'head', -0.30, -0.26, 0.10);

  // Legs stretched back along the floor with the knees bent up behind her.
  poseAim(st, rig, 'leftUpperLeg', 'leftLowerLeg', new THREE.Vector3(0.32, 0.0, -0.95));
  poseAim(st, rig, 'rightUpperLeg', 'rightLowerLeg', new THREE.Vector3(-0.18, 0.0, -0.98));
  poseAim(st, rig, 'leftLowerLeg', 'leftFoot', new THREE.Vector3(0.32, 0.80, -0.50));
  poseAim(st, rig, 'rightLowerLeg', 'rightFoot', new THREE.Vector3(-0.16, 0.86, -0.48));
  poseFoot(st, rig, 'left', new THREE.Vector3(0.16, 0.72, -0.67));
  poseFoot(st, rig, 'right', new THREE.Vector3(-0.08, 0.78, -0.62));

  // The hips node's rest height varies between VRM rigs, so lower the body by
  // measuring where the hip joint actually lands after the pelvis rotation.
  {
    st.hipsOffset.set(0, 0, 0);
    const kPre = poseKinematics(rig, st);
    const hipRef = kPre.P.leftUpperLeg || kPre.P.hips;
    const hipY0 = hipRef ? rig.toAvatar(hipRef).y : hipJointY;
    st.hipsOffset.set(0, 0.105 * scale - hipY0, -0.46 * scale);
  }

  // Elbows on the floor, chin resting in her hands. Place the hands relative
  // to the posed chin so this works for any body shape / turn.
  const k0 = poseKinematics(rig, st);
  const headP = k0.P.head ? rig.toAvatar(k0.P.head) : new THREE.Vector3(0, 0.42 * scale, 0.02 * scale);
  const headQ = k0.Q.head
    ? rig.rigQ.clone().multiply(k0.Q.head).multiply(rig.invRigQ)
    : new THREE.Quaternion();
  const headUp = new THREE.Vector3(0, 1, 0).applyQuaternion(headQ);
  const headFwd = new THREE.Vector3(0, 0, 1).applyQuaternion(headQ);
  const chin = headP.clone()
    .addScaledVector(headUp, -0.045 * scale)
    .addScaledVector(headFwd, 0.095 * scale);
  // Hands sit lower and slightly further forward than the desktop's chin-rest
  // (the user's eye: "lower them more") — framing the jaw from below instead
  // of perched right under the chin.
  const wristOff = new THREE.Vector3(0, -0.185 * scale, 0.10 * scale);
  const wristL = chin.clone().add(wristOff).add(new THREE.Vector3(0.09 * scale, 0, 0));
  const wristR = chin.clone().add(wristOff).add(new THREE.Vector3(-0.09 * scale, 0, 0));
  const handL = headFwd.clone().multiplyScalar(0.28).addScaledVector(headUp, 0.38).add(new THREE.Vector3(-0.86, 0, 0));
  const handR = headFwd.clone().multiplyScalar(0.28).addScaledVector(headUp, 0.38).add(new THREE.Vector3(0.86, 0, 0));
  poseIkArm(st, rig, 'left', wristL, new THREE.Vector3(0.61, -0.77, -0.17), { handDir: handL });
  poseIkArm(st, rig, 'right', wristR, new THREE.Vector3(-0.61, -0.77, -0.17), { handDir: handR });
}

// --- Floor sit / kneeling (seiza): knees down, shins flat, hands on thighs ----
function poseSeiza(st, rig) {
  const thighLen = rig.restPos.leftLowerLeg ? rig.restPos.leftLowerLeg.length() : 0.39;
  const shinLen = rig.restPos.leftFoot ? rig.restPos.leftFoot.length() : 0.455;
  const hipJointY = legHeight(rig);
  const scale = hipJointY / 0.964;
  // Knees on the floor in front, shins flat pointing back, sitting on heels.
  const kneeY = 0.07 * scale;
  const ankleY = 0.055 * scale;
  const targetHipY = kneeY + 0.17 * scale;
  st.hipsOffset.set(0, -(hipJointY - targetHipY), -0.02 * scale);

  setPoseEuler(st, rig, 'spine', 0.025, 0, 0);
  setPoseEuler(st, rig, 'chest', 0.025, 0, 0);
  setPoseEuler(st, rig, 'neck', 0.03, 0, 0);
  setPoseEuler(st, rig, 'head', 0.03, 0, 0);

  const vert = targetHipY - kneeY;
  const lat = 0.045 * scale;
  const fwd = Math.sqrt(Math.max(0.05, thighLen * thighLen - vert * vert - lat * lat));
  const shinDy = (ankleY - kneeY) / shinLen;
  for (const side of ['left', 'right']) {
    const s = side === 'left' ? 1 : -1;
    poseAim(st, rig, side + 'UpperLeg', side + 'LowerLeg', new THREE.Vector3(s * lat, -vert, fwd));
    poseAim(st, rig, side + 'LowerLeg', side + 'Foot', new THREE.Vector3(0, shinDy, -1));
    poseFoot(st, rig, side, new THREE.Vector3(0, -0.10, -1));
  }

  // Hands resting on her thighs — flat palms, not knife-hands. The IK's
  // minimum rotation preserves the rest palm facing (inward, toward the body),
  // which reads as a vertical chop; rolling each hand ±90° about its finger
  // axis lays the palm down on the thigh. (If the palms ever face UP instead,
  // flip both signs — one character each.)
  // Round 5 (user's eye): hands good, but the WRISTS still brushed the sweater
  // hem — slide a touch further forward toward the knees — and the arms read
  // "tucked in", so the elbow poles flare outward and the stance widens a hair.
  const handY = targetHipY + 0.030 * scale;
  const handZ = 0.18 * scale;
  poseIkArm(st, rig, 'left', new THREE.Vector3(0.115 * scale, handY, handZ), new THREE.Vector3(0.72, -0.15, -0.68), {
    handDir: new THREE.Vector3(0.02, -0.40, 0.92),
    handTwist: Math.PI / 2,
  });
  poseIkArm(st, rig, 'right', new THREE.Vector3(-0.115 * scale, handY, handZ), new THREE.Vector3(-0.72, -0.15, -0.68), {
    handDir: new THREE.Vector3(-0.02, -0.40, 0.92),
    handTwist: -Math.PI / 2,
  });
}

// --- Casual standing lean: weight on one hip, a relaxed contrapposto ----------
function poseCasualLean(st, rig) {
  const s = legHeight(rig) / 0.964;
  st.hipsOffset.set(-0.03 * s, 0, 0.01 * s);
  setPoseEuler(st, rig, 'hips', 0, 0, 0.06);
  setPoseEuler(st, rig, 'spine', 0.015, 0, -0.045);
  setPoseEuler(st, rig, 'chest', 0.01, 0.04, -0.035);
  setPoseEuler(st, rig, 'neck', 0.01, 0.05, -0.02);
  setPoseEuler(st, rig, 'head', 0.02, 0.10, -0.055);
  // Weight leg (her right) straight; left leg relaxed, soft knee, foot out.
  poseAim(st, rig, 'rightUpperLeg', 'rightLowerLeg', new THREE.Vector3(-0.02, -1, 0.02));
  poseAim(st, rig, 'rightLowerLeg', 'rightFoot', new THREE.Vector3(0, -1, 0.03));
  poseAim(st, rig, 'leftUpperLeg', 'leftLowerLeg', new THREE.Vector3(0.06, -0.98, 0.05));
  poseAim(st, rig, 'leftLowerLeg', 'leftFoot', new THREE.Vector3(0.04, -0.93, 0.30));
  poseFoot(st, rig, 'left', new THREE.Vector3(0.12, -0.15, 0.97));
}

/**
 * Build the rig from the loaded VRM: capture every pose bone's rest position and
 * quaternion, derive the avatar-space basis and body scale, then snapshot each
 * pose. Called once at load; a failure anywhere leaves poseRig null (the caller
 * catches it) and the avatar simply keeps its pre-pose behavior.
 */
function setupPoses(avatar) {
  poseRig = null;
  if (!avatar || !avatar.humanoid) return;
  const humanoid = avatar.humanoid;
  const getNode = (name) => humanoid.getNormalizedBoneNode(name) || null;
  const rigRoot = humanoid.normalizedHumanBonesRoot;
  if (!rigRoot) return;

  // Rig-local <-> avatar-space basis (avatar space: +X her left, +Y up, +Z
  // forward, as seen by the camera). Use the scene's base yaw (which includes
  // the VRM0 180° flip) so the conversion is exact.
  const sceneNode = avatar.scene;
  const savedRotY = sceneNode.rotation.y;
  sceneNode.rotation.y = baseSceneYaw;
  sceneNode.updateMatrixWorld(true);
  const rigQ = new THREE.Quaternion();
  rigRoot.getWorldQuaternion(rigQ);
  sceneNode.rotation.y = savedRotY;
  sceneNode.updateMatrixWorld(true);
  const invRigQ = rigQ.clone().invert();

  const bones = {};
  const restPos = {};
  const restQuat = {};
  for (const name of POSE_BONE_NAMES.concat(POSE_FINGER_NAMES)) {
    const node = getNode(name);
    if (!node) continue;
    bones[name] = node;
    restPos[name] = node.position.clone();
    restQuat[name] = node.quaternion.clone();
  }
  const restFinger = {};
  for (const side of ['left', 'right']) {
    const node = getNode(side + 'MiddleProximal');
    restFinger[side] = node ? node.position.clone().normalize() : null;
  }
  if (!bones.hips) return;

  const parentOf = (name) => {
    let p = POSE_PARENT[name];
    while (p && !bones[p]) p = POSE_PARENT[p];
    return p || null;
  };

  const restGlobal = {};
  for (const name of POSE_BONE_NAMES) {
    if (!bones[name]) continue;
    const p = parentOf(name);
    restGlobal[name] = restPos[name].clone();
    if (p) restGlobal[name].add(restGlobal[p]);
  }

  const rig = {
    bones, restPos, restQuat, restGlobal, rigQ, invRigQ, parentOf, restFinger,
    out: {},
    poses: {},
    bodyScale: 1,
  };
  rig.av = (x, y, z) => new THREE.Vector3(x, y, z).applyQuaternion(invRigQ);
  rig.toAvatar = (v) => v.clone().applyQuaternion(rigQ);
  // Avatar-space axes for the head turn rotation and the ambient layer.
  rig.axisY = rig.av(0, 1, 0);
  rig.axisX = rig.av(1, 0, 0);
  rig.axisZ = rig.av(0, 0, 1);

  // Body scale from hip-joint height (same measure the desktop uses).
  {
    let hipJointY = 0.85;
    if (restGlobal.leftUpperLeg) {
      const y = rig.toAvatar(restGlobal.leftUpperLeg).y;
      if (y > 0.1) hipJointY = y;
    }
    rig.bodyScale = Math.max(0.55, Math.min(1.6, hipJointY / 0.85));
  }

  const addPose = (name, fn) => {
    try {
      rig.poses[name] = buildPose(rig, fn);
    } catch (e) {
      rig.poses[name] = buildPose(rig, () => {});
      log('pose "' + name + '" build failed, using rest: ' + ((e && e.message) || e));
    }
  };
  addPose('stand', () => {});
  addPose('sit', (st) => poseChairSit(st, rig));
  addPose('think', (st) => poseThink(st, rig));
  addPose('lounge', (st) => poseLounge(st, rig));
  addPose('seiza', (st) => poseSeiza(st, rig));
  addPose('casuallean', (st) => poseCasualLean(st, rig));

  // Phone camera framing per pose: measure where her head lands in each pose and
  // how much extra room the pose needs, so placeCamera can follow her.
  const restHeadY = rig.restGlobal.head ? rig.toAvatar(rig.restGlobal.head).y : 1.45;
  for (const name of POSE_KEYS) {
    const k = poseKinematics(rig, rig.poses[name]);
    const headY = k.P.head ? rig.toAvatar(k.P.head).y : restHeadY;
    poseCamY[name] = headY - restHeadY;
    poseCamDist[name] = 1;
  }
  poseCamDist.sit = 1.12; // chair sit: pull back a touch so thighs read in frame
  poseCamDist.seiza = 1.15;  // floor poses: a touch more room on a small screen

  // Lounge gets the desktop's projection solver, tuned for a portrait phone:
  // project every posed joint (plus a little body/clothing volume and hair),
  // fit vertically and in depth to the WHOLE body — but fit horizontally to the
  // UPPER body only, so the kicked-up legs may fall out of frame. Same philosophy
  // as the standing frame ("crop the legs, never the crown"), and it's what keeps
  // lounge-Lily from reading tiny on a tall screen. The numbers land in logcat;
  // LOUNGE_ZOOM is the one-knob further pull-in if the eyes still want more.
  {
    const LOUNGE_ZOOM = 0.8; // pulled in by the user's eye: 1.0 still read too small
    const tanHalf = Math.tan(THREE.MathUtils.degToRad(camera.fov) / 2);
    const headTopOffset = Math.max(0.15, 0.16 * rig.bodyScale); // hair headroom
    const UPPER = ['head', 'neck', 'upperChest', 'chest',
      'leftShoulder', 'rightShoulder', 'leftUpperArm', 'rightUpperArm',
      'leftLowerArm', 'rightLowerArm', 'leftHand', 'rightHand'];
    const k = poseKinematics(rig, rig.poses.lounge);
    const aspect = camera.aspect || 0.5;
    const ky = 0.88 * tanHalf;
    const kx = 0.84 * tanHalf * aspect;
    let maxYp = -Infinity, minYm = Infinity, maxZ = -Infinity;
    let maxXu = -Infinity, minXu = Infinity;
    const track = (p, upper) => {
      maxYp = Math.max(maxYp, p.y + ky * p.z);
      minYm = Math.min(minYm, p.y - ky * p.z);
      maxZ = Math.max(maxZ, p.z);
      if (upper) {
        maxXu = Math.max(maxXu, p.x + kx * p.z);
        minXu = Math.min(minXu, p.x - kx * p.z);
      }
    };
    for (const n of POSE_BONE_NAMES) {
      if (!k.P[n]) continue;
      const upper = UPPER.indexOf(n) >= 0;
      const p = rig.toAvatar(k.P[n]);
      track(p, upper);
      // A little body/clothing volume around each joint.
      track(p.clone().add(new THREE.Vector3(0.035, -0.025, 0)), upper);
      track(p.clone().add(new THREE.Vector3(-0.035, -0.025, 0)), upper);
    }
    if (k.P.head) {
      const hp = rig.toAvatar(k.P.head);
      const hq = k.Q.head
        ? rig.rigQ.clone().multiply(k.Q.head).multiply(rig.invRigQ)
        : new THREE.Quaternion();
      const up = new THREE.Vector3(0, 1, 0).applyQuaternion(hq);
      const side = new THREE.Vector3(1, 0, 0).applyQuaternion(hq);
      // Hair/crown above the head joint plus hair volume at the sides.
      track(hp.clone().addScaledVector(up, headTopOffset * 0.96).add(new THREE.Vector3(0, 0.02, 0)), true);
      track(hp.clone().addScaledVector(side, 0.115 * rig.bodyScale).addScaledVector(up, 0.08 * rig.bodyScale), true);
      track(hp.clone().addScaledVector(side, -0.115 * rig.bodyScale).addScaledVector(up, 0.08 * rig.bodyScale), true);
    }
    const dY = (maxYp - minYm) / (2 * ky);
    // Clothing (dresses, sleeves, hair) extends beyond the joints sideways,
    // so give the horizontal fit some extra room.
    const dX = 1.3 * (maxXu - minXu) / (2 * kx);
    const dist = Math.max(dY, dX, maxZ + 0.3) * 1.04 * LOUNGE_ZOOM;
    // Centers: vertical from the whole body, horizontal from the upper body.
    // (Same midpoint the desktop's feasible-interval average reduces to.)
    poseCamAbs.lounge = {
      x: (maxXu + minXu) / 2,
      y: (maxYp + minYm) / 2,
      dist,
    };
    log('lounge cam: dist=' + dist.toFixed(2)
      + ' center=(' + poseCamAbs.lounge.x.toFixed(2) + ',' + poseCamAbs.lounge.y.toFixed(2) + ')'
      + ' dY=' + dY.toFixed(2) + ' dX=' + dX.toFixed(2) + ' zoom=' + LOUNGE_ZOOM);
  }

  poseRig = rig;
  // The ambient idle layer's precomputed activity poses (built once per VRM).
  rig.ambient = buildAmbientPoses(rig);

  // Measurement log — the phone's eyes. Posed joint heights land in logcat, so
  // pose/framing tuning happens from numbers (no screenshots required).
  try {
    const y = (n) => (rig.restGlobal[n] ? rig.toAvatar(rig.restGlobal[n]).y.toFixed(3) : '?');
    log('pose rig: scale=' + rig.bodyScale.toFixed(3) + ' headRest=' + y('head')
      + ' hipJoint=' + y('leftUpperLeg'));
    for (const name of POSE_KEYS) {
      if (name === 'stand') continue;
      const k = poseKinematics(rig, rig.poses[name]);
      const py = (n) => (k.P[n] ? rig.toAvatar(k.P[n]).y.toFixed(3) : '?');
      log('pose ' + name + ': headY=' + py('head') + ' handL=' + py('leftHand')
        + ' handR=' + py('rightHand') + ' footL=' + py('leftFoot') + ' camY=' + poseCamY[name].toFixed(3));
    }
  } catch (e) { log('pose log failed: ' + e.message); }
}

/** Write the blended pose onto the bones (weights cross-fade, slerp-normalized). */
function applyPose() {
  const rig = poseRig;
  if (!rig) return;
  for (const name of Object.keys(rig.bones)) {
    const node = rig.bones[name];
    const out = rig.out[name] || (rig.out[name] = new THREE.Quaternion());
    out.copy(rig.restQuat[name]);
    let cum = poseWeights.stand;
    for (const p of POSE_KEYS) {
      if (p === 'stand') continue;
      const w = poseWeights[p];
      if (w <= 0.0005) continue;
      const q = rig.poses[p] && rig.poses[p].quats[name];
      const denom = cum + w;
      if (q && denom > 1e-6) out.slerp(q, w / denom);
      cum += w;
    }
    node.quaternion.copy(out);
  }
  const hips = rig.bones.hips;
  if (hips) {
    const off = _poseOffset.set(0, 0, 0);
    for (const p of POSE_KEYS) {
      const w = poseWeights[p];
      if (w <= 0.0005) continue;
      const o = rig.poses[p] && rig.poses[p].hipsOffset;
      if (o) off.addScaledVector(o, w);
    }
    hips.position.copy(rig.restPos.hips).add(off.applyQuaternion(rig.invRigQ));
  }
}
const _poseOffset = new THREE.Vector3();

/** Ease the pose weights toward the target and write the frame. No-op without a rig. */
function updatePose(dt) {
  if (!poseRig) return;
  // The desktop's settle constant: a lower value = a more leisurely, human-like
  // drift into the new pose instead of darting.
  const k = 1 - Math.exp(-dt * 3.0);
  for (const p of POSE_KEYS) {
    const target = p === poseTarget ? 1 : 0;
    poseWeights[p] += (target - poseWeights[p]) * k;
    if (Math.abs(target - poseWeights[p]) < 0.0008) poseWeights[p] = target;
  }
  applyPose();
  placeCamera(); // framing follows the pose (and stays live under pan/zoom)
}

// ---- free will mode: she keeps herself busy (the desktop's Free Spirit) --------
//
// On a lazy random schedule she drifts between poses — the same 25–95 second
// gaps the desktop uses — and the pose cross-fade does the rest. Explicit
// intent always wins: a hand-picked pose (setPose) retires the mode. No mood
// flickers, on the desktop's hard-won lesson: a random expression landing on
// a random pose reads as a glitch, not aliveness.

let freeWill = false;
let freeWillTimer = null;
const FW_MIN_MS = 25000;   // the laziest gap between her decisions
const FW_MAX_MS = 95000;   // the "busiest" gap

function freeWillSchedule() {
  if (freeWillTimer) { clearTimeout(freeWillTimer); freeWillTimer = null; }
  if (!freeWill) return;
  freeWillTimer = setTimeout(freeWillTick, FW_MIN_MS + Math.random() * (FW_MAX_MS - FW_MIN_MS));
}

function freeWillTick() {
  freeWillTimer = null;
  if (!freeWill) return;
  // Drift to a different pose (the poseWeights cross-fade does the rest).
  const others = POSE_KEYS.filter((p) => p !== poseTarget);
  if (others.length) poseTarget = others[Math.floor(Math.random() * others.length)];
  freeWillSchedule();
}

// ---- ambient idle layer (tier 1, adapted from the desktop) --------------------
//
// The desktop's ambient system, adapted to the phone's frame loop. Layered on
// top of the selected pose and scaled by that pose's blend weight, with the
// same idle -> in -> active -> out machine, so she never freezes like a
// mannequin:
//   stand  : weight shifting | crossed arms | one hand on a random hip
//   sit    : posture slump (20-30 s) + sit-up reset | dangling feet (patterns cycle)
//   lounge : lazy air kicks | cat stretch (arms out flat + a big yawn)
//   anytime: slow glances away and back every 25-70 s (skipped while she's
//            talking or while the user is turning her head)
// The activity poses (cross / hip / cat stretch) are precomputed ONCE per VRM
// as quaternion deltas from rest, built with the same IK — the desktop's
// buildAmbientPoses, carried over verbatim.

const LEG_PATTERNS = {
  alternate: { ampL: 0.115, ampR: 0.115, delta: Math.PI, speed: 5.4 },
  together: { ampL: 0.085, ampR: 0.085, delta: 0.45, speed: 5.9 },
  left: { ampL: 0.125, ampR: 0.012, delta: 1.1, speed: 5.0 },
  right: { ampL: 0.012, ampR: 0.122, delta: 1.4, speed: 5.2 },
  slow: { ampL: 0.050, ampR: 0.055, delta: 0.7, speed: 3.1 },
};
const LEG_PATTERN_LIST = [
  { name: 'alternate', weight: 0.32 },
  { name: 'together', weight: 0.20 },
  { name: 'left', weight: 0.18 },
  { name: 'right', weight: 0.18 },
  { name: 'slow', weight: 0.12 },
];
const KICK_PATTERNS = {
  alternate: { ampL: 0.22, ampR: 0.22, delta: 3.0, speed: 2.8 },
  together: { ampL: 0.17, ampR: 0.17, delta: 0.35, speed: 2.4 },
  left: { ampL: 0.24, ampR: 0.035, delta: 1.2, speed: 2.6 },
  right: { ampL: 0.035, ampR: 0.24, delta: 1.4, speed: 2.7 },
  lazy: { ampL: 0.26, ampR: 0.13, delta: 2.2, speed: 2.0 },
};
const KICK_PATTERN_LIST = [
  { name: 'alternate', weight: 0.32 },
  { name: 'left', weight: 0.20 },
  { name: 'right', weight: 0.20 },
  { name: 'together', weight: 0.14 },
  { name: 'lazy', weight: 0.14 },
];
const STAND_ACTIVITIES = [
  { name: 'shift', weight: 0.36 },
  { name: 'cross', weight: 0.24 },
  { name: 'hipL', weight: 0.20 },
  { name: 'hipR', weight: 0.20 },
];
const LOUNGE_ACTIVITIES = [
  { name: 'kicks', weight: 0.55 },
  { name: 'stretch', weight: 0.45 },
];
const AMBIENT_ARM_BONES = [
  'leftShoulder', 'leftUpperArm', 'leftLowerArm', 'leftHand',
  'rightShoulder', 'rightUpperArm', 'rightLowerArm', 'rightHand',
  ...POSE_FINGER_NAMES,
];
const AMBIENT_STRETCH_BONES = [
  'spine', 'chest', 'upperChest', 'neck', 'head',
  'leftShoulder', 'leftUpperArm', 'leftLowerArm', 'leftHand',
  'rightShoulder', 'rightUpperArm', 'rightLowerArm', 'rightHand',
  ...POSE_FINGER_NAMES,
];
const _ambQ1 = new THREE.Quaternion();
const _ambQ2 = new THREE.Quaternion();
const _ambDelta = new THREE.Quaternion();

function smooth01(x) {
  const t = Math.max(0, Math.min(1, x));
  return t * t * (3 - 2 * t);
}

function pickFromWeighted(list) {
  let total = 0;
  for (const it of list) total += it.weight;
  let r = Math.random() * total;
  for (const it of list) { r -= it.weight; if (r <= 0) return it.name; }
  return list[list.length - 1].name;
}

function legOsc(p) { return Math.sin(p) + 0.22 * Math.sin(2 * p + 0.7); }
function kickOsc(p) { return Math.sin(p) + 0.20 * Math.sin(2 * p + 0.4); }

// Right-multiply a bone by a rotation expressed in the rig's avatar axes
// (pitch = lean forward, yaw = turn to her left, roll = tilt to her right),
// scaled by weight so it fades with the pose / activity blend. The desktop's,
// unchanged — signed angles go in the angle slots, positive weight last.
function mulAmbientRot(node, rig, pitch, yaw, roll, weight) {
  if (!node || weight <= 0.001) return;
  const p = pitch * weight, y = yaw * weight, r = roll * weight;
  if (Math.abs(p) + Math.abs(y) + Math.abs(r) < 1e-6) return;
  _ambQ1.identity();
  if (y) _ambQ1.multiply(_ambQ2.setFromAxisAngle(rig.axisY, y));
  if (p) _ambQ1.multiply(_ambQ2.setFromAxisAngle(rig.axisX, p));
  if (r) _ambQ1.multiply(_ambQ2.setFromAxisAngle(rig.axisZ, r));
  node.quaternion.multiply(_ambQ1);
}

// Blend a precomputed delta set (rest -> activity target) onto the bones.
function applyDeltaSet(deltas, w) {
  if (!deltas || w <= 0.001 || !poseRig) return;
  const wc = Math.min(1, w);
  for (const name in deltas) {
    const node = poseRig.bones[name];
    if (!node) continue;
    _ambDelta.identity();
    _ambDelta.slerp(deltas[name], wc);
    node.quaternion.multiply(_ambDelta);
  }
}

const ambient = {
  stand: { activity: null, phase: 'idle', timer: 3.0, hold: 0, blend: 0, fadeIn: 1.0, fadeOut: 1.1, last: null },
  sit: {
    dump: { phase: 'gap', gapTimer: 6.0, progress: 0, dur: 25, amount: 0, strength: 1 },
    pattern: 'alternate', patternTimer: 3.0,
    legPhase: 0, legSpeed: 5.4, legSpeedTgt: 5.4,
    legDelta: Math.PI, legDeltaTgt: Math.PI,
    legAmpL: 0, legAmpLTgt: 0.11, legAmpR: 0, legAmpRTgt: 0.11,
  },
  lounge: {
    activity: null, phase: 'idle', timer: 3.0, hold: 0, blend: 0, fadeIn: 1.2, fadeOut: 1.2, last: null,
    kickPattern: 'alternate', kickPatternTimer: 3.0,
    kickPhase: 0, kickSpeed: 2.8, kickSpeedTgt: 2.8,
    kickDelta: Math.PI, kickDeltaTgt: Math.PI,
    kickAmpL: 0, kickAmpLTgt: 0.2, kickAmpR: 0, kickAmpRTgt: 0.2,
    stretchEnv: 0, yawnOpen: 0,
  },
};

// --- Precomputed activity target poses (built once per loaded VRM) ------------
function buildAmbientPoses(rig) {
  const s = legHeight(rig) / 0.964;

  const pt = (name) => (rig.restGlobal[name] ? rig.toAvatar(rig.restGlobal[name]) : null);
  const shL = pt('leftUpperArm') || new THREE.Vector3(0.129 * s, 1.415 * s, -0.02);
  const shR = pt('rightUpperArm') || new THREE.Vector3(-0.129 * s, 1.415 * s, -0.02);
  const chestP = pt('upperChest') || pt('chest') || pt('spine') || new THREE.Vector3(0, 1.3 * s, 0);
  const hipsP = pt('hips') || new THREE.Vector3(0, 1.0 * s, 0);
  const shY = (shL.y + shR.y) / 2;
  const zF = chestP.z;

  // Arms crossed over her chest: left forearm passes in front and slightly
  // higher than the right, each hand resting near the opposite arm.
  const cross = buildPose(rig, (st) => {
    setPoseEuler(st, rig, 'leftShoulder', 0, -0.14, 0);
    setPoseEuler(st, rig, 'rightShoulder', 0, 0.14, 0);
    poseIkArm(st, rig, 'left', new THREE.Vector3(-0.082 * s, shY - 0.132 * s, zF + 0.138 * s), new THREE.Vector3(0.55, -0.80, 0.10), {
      handDir: new THREE.Vector3(-0.90, 0.24, 0.10),
    });
    poseIkArm(st, rig, 'right', new THREE.Vector3(0.074 * s, shY - 0.184 * s, zF + 0.112 * s), new THREE.Vector3(-0.55, -0.80, 0.08), {
      handDir: new THREE.Vector3(0.90, 0.16, 0.06),
    });
    poseCurlFingers(st, rig, 'left', 0.55, 0.3);
    poseCurlFingers(st, rig, 'right', 0.55, 0.3);
  });

  // One hand on a hip (left / right are separate so either can be picked).
  const hipY = hipsP.y + 0.068 * s;
  const buildHip = (side) => buildPose(rig, (st) => {
    const sx = side === 'left' ? 1 : -1;
    poseIkArm(st, rig, side, new THREE.Vector3(sx * 0.150 * s, hipY, zF - 0.012 * s), new THREE.Vector3(sx * 0.95, -0.22, -0.18), {
      handDir: new THREE.Vector3(sx * -0.24, -0.52, 0.82),
    });
    poseCurlFingers(st, rig, side, 0.5, 0.25);
  });

  // Cat stretch for the lounging pose: torso flattens toward the floor and
  // both arms reach all the way forward along the surface, palms flat.
  const baseLounge = rig.poses.lounge;
  const catStretch = buildPose(rig, (st) => {
    for (const name of Object.keys(st.quats)) {
      if (baseLounge.quats[name]) st.quats[name] = baseLounge.quats[name].clone();
    }
    st.hipsOffset.copy(baseLounge.hipsOffset);
    setPoseEuler(st, rig, 'spine', -0.10, 0, 0);
    setPoseEuler(st, rig, 'chest', -0.08, 0, 0);
    setPoseEuler(st, rig, 'upperChest', -0.04, 0, 0);
    setPoseEuler(st, rig, 'neck', -0.42, -0.18, 0.02);
    setPoseEuler(st, rig, 'head', -0.34, -0.28, 0.12);
    setPoseEuler(st, rig, 'leftShoulder', 0, -0.22, 0);
    setPoseEuler(st, rig, 'rightShoulder', 0, 0.22, 0);
    const k = poseKinematics(rig, st);
    const armL = (rig.restPos.leftLowerArm ? rig.restPos.leftLowerArm.length() : 0.23)
      + (rig.restPos.leftHand ? rig.restPos.leftHand.length() : 0.225);
    const sL = k.P.leftUpperArm ? rig.toAvatar(k.P.leftUpperArm) : new THREE.Vector3(0.13 * s, 0.16 * s, 0.32 * s);
    const sR = k.P.rightUpperArm ? rig.toAvatar(k.P.rightUpperArm) : new THREE.Vector3(-0.13 * s, 0.16 * s, 0.32 * s);
    const dirL = new THREE.Vector3(0.36, -0.12, 0.925).normalize();
    const dirR = new THREE.Vector3(-0.36, -0.12, 0.925).normalize();
    poseIkArm(st, rig, 'left', sL.clone().addScaledVector(dirL, armL * 0.985), new THREE.Vector3(0.45, -0.70, -0.55), {
      handDir: new THREE.Vector3(0.16, -0.06, 0.985),
    });
    poseIkArm(st, rig, 'right', sR.clone().addScaledVector(dirR, armL * 0.985), new THREE.Vector3(-0.45, -0.70, -0.55), {
      handDir: new THREE.Vector3(-0.16, -0.06, 0.985),
    });
    poseCurlFingers(st, rig, 'left', 0.12, 0.08);
    poseCurlFingers(st, rig, 'right', 0.12, 0.08);
  });

  const toDeltas = (pose, bones, basePose) => {
    const out = {};
    for (const name of bones) {
      const target = pose.quats[name];
      const base = basePose ? basePose.quats[name] : rig.restQuat[name];
      if (!rig.bones[name] || !target || !base) continue;
      out[name] = base.clone().invert().multiply(target);
    }
    return out;
  };

  return {
    cross: toDeltas(cross, AMBIENT_ARM_BONES),
    hipL: toDeltas(buildHip('left'), AMBIENT_ARM_BONES),
    hipR: toDeltas(buildHip('right'), AMBIENT_ARM_BONES),
    catStretch: toDeltas(catStretch, AMBIENT_STRETCH_BONES, baseLounge),
  };
}

// --- The idle -> in -> active -> out machine (the desktop's, per pose) --------
function updateStandState(dt) {
  const a = ambient.stand;
  const active = poseTarget === 'stand' && poseWeights.stand > 0.7;
  if (!active) {
    if (a.activity) {
      if (a.phase !== 'out') a.phase = 'out';
    } else if (a.timer > 3.5) {
      a.timer = 2.0 + Math.random() * 1.5;
    }
    if (a.phase === 'idle') return;
  } else if (a.phase === 'idle') {
    a.timer -= dt;
    if (a.timer <= 0) {
      const pool = STAND_ACTIVITIES.filter((x) => x.name !== a.last);
      const pick = pickFromWeighted(pool);
      a.activity = pick;
      a.phase = 'in';
      a.blend = 0;
      a.fadeIn = pick === 'shift' ? 1.6 : 1.0;
      a.fadeOut = pick === 'shift' ? 1.6 : 1.1;
      a.hold = pick === 'shift' ? 8 + Math.random() * 6
        : (pick === 'cross' ? 4.5 + Math.random() * 3.5 : 5 + Math.random() * 4);
      log('ambient stand: ' + pick);
    }
  }
  if (a.phase === 'in') {
    a.blend += dt / a.fadeIn;
    if (a.blend >= 1) { a.blend = 1; a.phase = 'active'; }
  } else if (a.phase === 'active') {
    a.hold -= dt;
    if (a.hold <= 0) a.phase = 'out';
  } else if (a.phase === 'out') {
    a.blend -= dt / a.fadeOut;
    if (a.blend <= 0) {
      a.blend = 0;
      a.last = a.activity;
      a.activity = null;
      a.phase = 'idle';
      a.timer = 5 + Math.random() * 9;
    }
  }
}

function updateSitState(dt) {
  const a = ambient.sit;
  const active = poseTarget === 'sit' && poseWeights.sit > 0.7;

  // Posture slump machine: lean in over the first 20% of a 20-30 s slump,
  // hold, straighten up over the last 20% (the sit-up reset), rest, repeat.
  const d = a.dump;
  if (active) {
    if (d.phase === 'gap') {
      d.gapTimer -= dt;
      d.amount = Math.max(0, d.amount - dt / 1.5);
      if (d.gapTimer <= 0) {
        d.phase = 'slump';
        d.progress = 0;
        d.amount = 0;
        d.dur = 20 + Math.random() * 10;
      }
    } else {
      d.progress += dt / d.dur;
      // Envelope tuned by the user's eye (2026-12-24): lean in over the first
      // quarter, hold, straighten over the last quarter. The middle hold — the
      // "looking down" part — is deliberately shorter than the original so the
      // slump never drags.
      d.amount = smooth01(Math.min(1, d.progress / 0.25))
        * (1 - smooth01(Math.max(0, (d.progress - 0.6) / 0.25)));
      if (d.progress >= 1) {
        d.phase = 'gap';
        d.gapTimer = 8 + Math.random() * 12;
        d.amount = 0;
      }
    }
  } else {
    d.amount = Math.max(0, d.amount - dt / 1.0);
    if (d.phase !== 'gap') { d.phase = 'gap'; d.gapTimer = 3 + Math.random() * 4; }
  }

  // Dangling feet: the pattern cycles every few seconds; speed, phase offset
  // and amplitudes ease toward the picked pattern so transitions morph.
  const dangleOn = active;
  a.patternTimer -= dt;
  if (a.patternTimer <= 0 && dangleOn) {
    a.pattern = pickFromWeighted(LEG_PATTERN_LIST);
    a.patternTimer = 4 + Math.random() * 4;
    const p = LEG_PATTERNS[a.pattern];
    a.legSpeedTgt = p.speed;
    a.legDeltaTgt = p.delta;
    a.legAmpLTgt = p.ampL;
    a.legAmpRTgt = p.ampR;
  }
  if (!dangleOn) { a.legAmpLTgt = 0; a.legAmpRTgt = 0; }
  const ease = Math.min(1, dt * 1.5);
  a.legSpeed += (a.legSpeedTgt - a.legSpeed) * ease;
  a.legDelta += (a.legDeltaTgt - a.legDelta) * ease;
  a.legAmpL += (a.legAmpLTgt - a.legAmpL) * ease;
  a.legAmpR += (a.legAmpRTgt - a.legAmpR) * ease;
  a.legPhase += a.legSpeed * dt;
}

function updateLoungeState(dt) {
  const a = ambient.lounge;
  const active = poseTarget === 'lounge' && poseWeights.lounge > 0.7;
  // The same machine as standing, with the lounge's pools and holds.
  if (!active) {
    if (a.activity) {
      if (a.phase !== 'out') a.phase = 'out';
    } else if (a.timer > 3.5) {
      a.timer = 2.0 + Math.random() * 1.5;
    }
  } else if (a.phase === 'idle') {
    a.timer -= dt;
    if (a.timer <= 0) {
      const pool = LOUNGE_ACTIVITIES.filter((x) => x.name !== a.last);
      const pick = pickFromWeighted(pool);
      a.activity = pick;
      a.phase = 'in';
      a.blend = 0;
      a.fadeIn = pick === 'stretch' ? 1.6 : 1.2;
      a.fadeOut = 1.2;
      a.hold = pick === 'stretch' ? 3.8 : 8 + Math.random() * 6;
      log('ambient lounge: ' + pick);
    }
  }
  if (a.phase === 'in') {
    a.blend += dt / a.fadeIn;
    if (a.blend >= 1) { a.blend = 1; a.phase = 'active'; }
  } else if (a.phase === 'active') {
    a.hold -= dt;
    if (a.hold <= 0) a.phase = 'out';
  } else if (a.phase === 'out') {
    a.blend -= dt / a.fadeOut;
    if (a.blend <= 0) {
      a.blend = 0;
      a.last = a.activity;
      a.activity = null;
      a.phase = 'idle';
      a.timer = 5 + Math.random() * 9;
    }
  }

  // Lazy air kicks: oscillation with cycling patterns; amps fade with the blend.
  const kickOn = active && a.activity === 'kicks';
  a.kickPatternTimer -= dt;
  if (a.kickPatternTimer <= 0 && kickOn) {
    a.kickPattern = pickFromWeighted(KICK_PATTERN_LIST);
    a.kickPatternTimer = 5 + Math.random() * 5;
    const p = KICK_PATTERNS[a.kickPattern];
    a.kickSpeedTgt = p.speed;
    a.kickDeltaTgt = p.delta;
    a.kickAmpLTgt = p.ampL;
    a.kickAmpRTgt = p.ampR;
  }
  if (!kickOn) { a.kickAmpLTgt = 0; a.kickAmpRTgt = 0; }
  const ease = Math.min(1, dt * 1.5);
  a.kickSpeed += (a.kickSpeedTgt - a.kickSpeed) * ease;
  a.kickDelta += (a.kickDeltaTgt - a.kickDelta) * ease;
  const ampScale = kickOn ? a.blend : 0;
  a.kickAmpL += (a.kickAmpLTgt * ampScale - a.kickAmpL) * ease;
  a.kickAmpR += (a.kickAmpRTgt * ampScale - a.kickAmpR) * ease;
  a.kickPhase += a.kickSpeed * dt;

  // Cat-stretch envelope + yawn flutter (mouth only — the phone has no yawn-eye).
  const stretchOn = a.activity === 'stretch' && a.phase !== 'out';
  a.stretchEnv += ((stretchOn ? a.blend : 0) - a.stretchEnv) * Math.min(1, dt * 1.2);
  const tNow = performance.now() * 0.001;
  a.yawnOpen = a.stretchEnv > 0.55
    ? ((a.stretchEnv - 0.55) / 0.45) * (0.55 + 0.45 * Math.sin(tNow * 2.6))
    : 0;
}

// Idle glances: a slow out-and-back head turn every 25-70 s so she reads as
// present in the room — skipped while she's talking or while the user is
// turning her head (the desktop's guards, for the same reasons).
let glanceStart = 0, glanceDur = 1, glanceYawT = 0, glancePitchT = 0;
let glanceYaw = 0, glancePitch = 0;
let glanceAt = performance.now() + 9000 + Math.random() * 8000;

function updateGlance() {
  const nowMs = performance.now();
  if (!speaking && orbitDragKind !== 'head') {
    if (glanceStart === 0 && nowMs >= glanceAt) {
      glanceStart = nowMs;
      glanceDur = 3500 + Math.random() * 2500;
      glanceYawT = (Math.random() * 2 - 1) * 0.38;
      glancePitchT = (Math.random() * 2 - 1) * 0.12;
    }
  }
  if (glanceStart > 0) {
    const tau = (nowMs - glanceStart) / glanceDur;
    if (tau >= 1) {
      glanceStart = 0;
      glanceYaw = 0;
      glancePitch = 0;
      glanceAt = nowMs + 25000 + Math.random() * 45000;
    } else {
      const env = Math.sin(Math.PI * tau); // slow out-and-back
      glanceYaw = glanceYawT * env;
      glancePitch = glancePitchT * env;
    }
  } else {
    glanceYaw = 0;
    glancePitch = 0;
  }
}

function updateAmbientState(dt) {
  if (!poseRig) return;
  updateStandState(dt);
  updateSitState(dt);
  updateLoungeState(dt);
  updateGlance();
}

// Writes the ambient deltas onto the bones — multiplicative, so it must run
// AFTER applyPose/animateBody have written the base quaternions.
function applyAmbient(elapsed) {
  if (!poseRig || !poseRig.ambient) return;
  const rig = poseRig;
  const amb = rig.ambient;

  // --- Stand: weight shift / crossed arms / hand on hip ---
  const a = ambient.stand;
  const wStand = a.blend * poseWeights.stand;
  if (a.activity && wStand > 0.002) {
    if (a.activity === 'shift') {
      const s = Math.sin(elapsed * 0.9);
      const hips = rig.bones.hips;
      if (hips) {
        mulAmbientRot(hips, rig, 0, 0, 0.035 * s, wStand);
        hips.position.x += 0.012 * s * wStand;
      }
      const spine = rig.bones.spine;
      if (spine) mulAmbientRot(spine, rig, 0, 0, -0.022 * s, wStand);
    } else if (a.activity === 'cross') {
      applyDeltaSet(amb.cross, wStand);
    } else if (a.activity === 'hipL') {
      applyDeltaSet(amb.hipL, wStand);
    } else if (a.activity === 'hipR') {
      applyDeltaSet(amb.hipR, wStand);
    }
  }

  // --- Sit: posture slump + dangling feet ---
  const s = ambient.sit;
  const wSit = poseWeights.sit;
  if (wSit > 0.05) {
    const d = s.dump;
    const amt = d.amount * (d.strength || 1) * wSit;
    if (amt > 0.002) {
      if (rig.bones.spine) mulAmbientRot(rig.bones.spine, rig, 0.09, 0, 0, amt);
      if (rig.bones.chest) mulAmbientRot(rig.bones.chest, rig, 0.07, 0, 0, amt);
      if (rig.bones.neck) mulAmbientRot(rig.bones.neck, rig, 0.10, 0, 0, amt);
      if (rig.bones.head) mulAmbientRot(rig.bones.head, rig, 0.13, 0, 0, amt);
    }
    if (s.legAmpL > 0.002 || s.legAmpR > 0.002) {
      if (rig.bones.leftLowerLeg) mulAmbientRot(rig.bones.leftLowerLeg, rig, s.legAmpL * legOsc(s.legPhase), 0, 0, wSit);
      if (rig.bones.rightLowerLeg) mulAmbientRot(rig.bones.rightLowerLeg, rig, s.legAmpR * legOsc(s.legPhase + s.legDelta), 0, 0, wSit);
    }
  }

  // --- Lounge: lazy air kicks + cat stretch ---
  const l = ambient.lounge;
  const wL = poseWeights.lounge;
  if (wL > 0.05) {
    if (l.kickAmpL > 0.002 || l.kickAmpR > 0.002) {
      if (rig.bones.leftLowerLeg) mulAmbientRot(rig.bones.leftLowerLeg, rig, l.kickAmpL * kickOsc(l.kickPhase), 0, 0, wL);
      if (rig.bones.rightLowerLeg) mulAmbientRot(rig.bones.rightLowerLeg, rig, l.kickAmpR * kickOsc(l.kickPhase + l.kickDelta), 0, 0, wL);
    }
    if (l.activity === 'stretch' && l.blend > 0.002) {
      applyDeltaSet(amb.catStretch, l.blend * wL);
    }
  }
}

let mouthClock = 0;      // seconds until the next viseme
let hotViseme = 'aa';    // the viseme currently being held
let hotAmp = 0.7;
let syllablePhase = 0;

let blinkClock = 0;
let blinkAt = 2.5 + Math.random() * 3.0;

let headNode = null;
let chestNode = null;
let baseHead = null;
let baseChest = null;

let running = false;
let lastFrame = 0;
let elapsed = 0;
let frames = 0;
let fpsClock = 0;

// Presentation knobs, controlled from the settings panel.
let backdrop = 'gradient';
let fpsCap = 0;        // 0 = every display frame
let frameAccum = 0;
let lightScale = 0.85; // scene-light multiplier; the settings slider owns it

// Manual framing: pan is relative to the visible height, zoom scales it.
const BASE_EXTENT = 1.00;
let avatarExtentMul = 1;   // Assistant (chibi proportions) is framed further back so it matches the cast's size
let avatarCenterY = null;  // bbox centre for the special framing
let baseHeadY = 1.45;
let viewPanX = 0;
let viewPanY = 0;
let viewZoom = 1;

const panelGradient =
  'radial-gradient(120% 90% at 50% 0%, #1b2334 0%, #121826 45%, #0b0e16 100%)';
const panelScrim = 'rgba(8, 11, 18, 0.55)';

/**
 * The panel's own backdrop lives in CSS, because the WebGL canvas is already transparent.
 * Gradient is the default, transparent lets the chat wallpaper through untouched, scrim
 * is a faint dark wash, and 'photo' puts the user's own picture (or GIF — CSS animates
 * those natively, no code) behind a dark wash so her face and the UI stay readable.
 */
let photoName = null; // user's background photo/GIF filename, served at /avatar/background/

function applyBackdrop() {
  const value = backdrop === 'transparent' ? 'transparent'
    : backdrop === 'scrim' ? panelScrim
    : backdrop === 'photo' && photoName
      ? `linear-gradient(rgba(8, 11, 18, 0.5), rgba(8, 11, 18, 0.5)), url('/avatar/background/${photoName}') center / cover no-repeat`
      : panelGradient;
  document.documentElement.style.background = value;
  document.body.style.background = value;
}

window.lily = {
  setSpeaking(value) {
    speaking = !!value;
    if (speaking) {
      startedAt = performance.now();
      // Start with the mouth open; silence reads as a stalled avatar otherwise.
      mouthClock = 0;
    } else {
      for (const v of VISEMES) targets[v] = 0;
    }
  },

  // Called when the panel is detached from the screen so the GPU can go idle.
  setPaused(value) {
    if (value) stopLoop(); else startLoop();
  },

  /** gradient | transparent | scrim | photo, without reloading the model. */
  setBackdrop(name, photo) {
    backdrop = String(name || 'gradient');
    if (backdrop === 'photo') {
      // Sanitize the filename hard — it only ever builds a local URL.
      photoName = String(photo || '').replace(/[^A-Za-z0-9_.\-]/g, '') || null;
      if (!photoName) backdrop = 'gradient';
    } else {
      photoName = null;
    }
    applyBackdrop();
  },

  /** Her lighting: ~0.3 (moody, sits inside a dark background) to ~1.3 (bright). */
  setLightScale(value) {
    const v = Number(value);
    lightScale = Number.isFinite(v) ? Math.max(0.2, Math.min(1.5, v)) : 0.85;
    applyLightScale();
  },

  /** 0 for the display's own rate, otherwise a hard cap such as 30 or 15. */
  setFps(value) {
    const n = Number(value);
    fpsCap = Number.isFinite(n) && n > 0 ? n : 0;
    frameAccum = 0;
  },

  /**
   * Manual framing from the adjust overlay. Offsets are fractions of the visible height;
   * positive pan moves her right/down. Zoom > 1 moves the camera closer.
   */
  setView(px, py, zoom) {
    viewPanX = Math.max(-1, Math.min(1, Number(px) || 0));
    viewPanY = Math.max(-1, Math.min(1, Number(py) || 0));
    const z = Number(zoom);
    viewZoom = Number.isFinite(z) ? Math.max(0.5, Math.min(3, z)) : 1;
    if (vrm) placeCamera();
  },

  /**
   * Mood → face. 'neutral' | 'happy' | 'relaxed' | 'sad' | 'angry' | 'surprised'.
   * Unknown names are ignored; a mood this VRM lacks is skipped gracefully.
   */
  setMood(name) {
    const key = String(name || '').toLowerCase();
    if (!MOODS.includes(key)) return;
    currentMood = key;
    applyMood();
  },

  /** Pose → body. 'stand' | 'sit' | 'think' | 'lounge' (forgiving aliases accepted). */
  setPose(name) {
    poseTarget = canonicalPose(name);
    // Explicit intent always wins (the desktop's rule): a hand-picked pose
    // retires Free Will. On launch Kotlin re-sends the restored freeWill state
    // right after the saved pose, so a restored session survives this.
    if (freeWill) {
      freeWill = false;
      freeWillSchedule();
      log('free will: retired by explicit pose');
    }
    log('pose -> ' + poseTarget);
  },

  /** Free Will mode: she drifts between poses on a lazy random schedule. */
  setFreeWill(value) {
    freeWill = !!value;
    log('free will: ' + (freeWill ? 'on' : 'off'));
    freeWillSchedule();
  },

  /** Orbiting mode on/off (menu toggle). Off = she stays put; drags do nothing. */
  setOrbiting(value) {
    orbitMode = !!value;
    orbitDragKind = null;
    log('orbit mode ' + (orbitMode ? 'on' : 'off'));
  },

  ping() { return speaking ? 'speaking' : 'idle'; },
};

// ---- renderer ------------------------------------------------------------

const canvas = document.getElementById('c');

try {
  renderer = new THREE.WebGLRenderer({
    canvas,
    antialias: true,
    alpha: true,
    powerPreference: 'high-performance',
  });
} catch (err) {
  setNote('This phone could not start the 3D renderer.');
  sendFailed('WebGL unavailable: ' + err.message);
  throw err;
}

renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.5));
renderer.outputColorSpace = THREE.SRGBColorSpace;
renderer.setClearColor(0x000000, 0);

camera = new THREE.PerspectiveCamera(30, 1, 0.05, 30);

// Unlit VRM materials ignore lights, but the fallback PBR path does not, so a soft key
// light keeps a non-toon material from rendering black. Both intensities scale by
// lightScale (the settings slider) so her face can sit inside a moody background
// photo/GIF without reading as pasted-on.
const ambientLight = new THREE.AmbientLight(0xffffff, 1.35);
scene.add(ambientLight);
const key = new THREE.DirectionalLight(0xffffff, 0.6);
key.position.set(0.4, 2.4, 2.6);
scene.add(key);
const LIGHT_BASE_AMBIENT = 1.35;
const LIGHT_BASE_KEY = 0.6;
function applyLightScale() {
  ambientLight.intensity = LIGHT_BASE_AMBIENT * lightScale;
  key.intensity = LIGHT_BASE_KEY * lightScale;
}

function resize() {
  const w = Math.max(1, canvas.clientWidth);
  const h = Math.max(1, canvas.clientHeight);
  renderer.setSize(w, h, false);
  camera.aspect = w / h;
  camera.updateProjectionMatrix();
}

if (window.ResizeObserver) {
  new ResizeObserver(resize).observe(canvas);
} else {
  window.addEventListener('resize', resize);
}
resize();

// ---- orbiting mode -------------------------------------------------------------
//
// Ported from the desktop: the menu toggle turns orbiting on, then dragging
// turns her. A drag that starts near her HEAD turns/tilts the head (human neck
// limits, the desktop's values); a drag anywhere else rotates the whole model
// around the vertical axis. Off = she stays put, so a pocket never spins her
// by accident. Both angles ease toward the finger at the desktop's rate and
// persist across restarts.
//
// One deliberate phone deviation: the desktop needs a precise hand-grab to orbit
// because dragging elsewhere moves the window; the phone has no such conflict,
// so any non-head drag orbits. (Head-pats stay a desktop-only luxury.)

// Human neck limits for the head turn (desktop's values).
const HEAD_YAW_LIMIT = 1.257; // ~72 deg each way
const HEAD_PITCH_UP = 0.61;   // looking up, ~35 deg
const HEAD_PITCH_DOWN = 0.70; // looking down, ~40 deg

let orbitMode = false; // menu toggle; off = drags do nothing
let orbitYaw = 0;
let orbitTargetYaw = 0;
let headYaw = 0, headTargetYaw = 0;
let headPitch = 0, headTargetPitch = 0;
let orbitDragKind = null; // 'head' | 'body' | null while dragging
let orbitDragX = 0;
let orbitDragY = 0;

try {
  const sy = Number(localStorage.getItem('lily.orbitYaw'));
  if (Number.isFinite(sy)) orbitTargetYaw = orbitYaw = sy;
  const hy = Number(localStorage.getItem('lily.headYaw'));
  const hp = Number(localStorage.getItem('lily.headPitch'));
  if (Number.isFinite(hy)) headTargetYaw = headYaw = hy;
  if (Number.isFinite(hp)) headTargetPitch = headPitch = hp;
} catch (e) { /* storage unavailable - the angles just won't persist */ }

function clampHeadRotation(yaw, pitch) {
  const y = Number.isFinite(yaw) ? yaw : 0;
  const p = Number.isFinite(pitch) ? pitch : 0;
  return [Math.max(-HEAD_YAW_LIMIT, Math.min(HEAD_YAW_LIMIT, y)),
          Math.max(-HEAD_PITCH_UP, Math.min(HEAD_PITCH_DOWN, p))];
}

function persistOrbit() {
  try {
    localStorage.setItem('lily.orbitYaw', String(orbitTargetYaw));
    localStorage.setItem('lily.headYaw', String(headTargetYaw));
    localStorage.setItem('lily.headPitch', String(headTargetPitch));
  } catch (e) { /* ignore */ }
}

// Eased body yaw + head turn, then the scene rotation - the desktop's applyOrbit,
// unchanged: the drag feels connected to the finger, then settles.
function applyOrbit(dt) {
  if (!vrm) return;
  if (orbitYaw !== orbitTargetYaw) {
    const k = 1 - Math.exp(-dt * 22);
    orbitYaw += (orbitTargetYaw - orbitYaw) * k;
    if (Math.abs(orbitTargetYaw - orbitYaw) < 0.0005) orbitYaw = orbitTargetYaw;
  }
  if (headYaw !== headTargetYaw || headPitch !== headTargetPitch) {
    const k = 1 - Math.exp(-dt * 22);
    headYaw += (headTargetYaw - headYaw) * k;
    headPitch += (headTargetPitch - headPitch) * k;
    if (Math.abs(headTargetYaw - headYaw) < 0.0004) headYaw = headTargetYaw;
    if (Math.abs(headTargetPitch - headPitch) < 0.0004) headPitch = headTargetPitch;
  }
  vrm.scene.rotation.y = baseSceneYaw + orbitYaw;
}

// Quaternion for the head turn (yaw about up, pitch about left-right), using the
// rig's avatar-space axes when available.
function headRotationQuat() {
  if (poseRig && poseRig.axisY && poseRig.axisX) {
    const qYaw = new THREE.Quaternion().setFromAxisAngle(poseRig.axisY, headYaw);
    const qPitch = new THREE.Quaternion().setFromAxisAngle(poseRig.axisX, headPitch);
    return qYaw.multiply(qPitch);
  }
  return new THREE.Quaternion().setFromAxisAngle(new THREE.Vector3(0, 1, 0), headYaw)
    .multiply(new THREE.Quaternion().setFromAxisAngle(new THREE.Vector3(1, 0, 0), headPitch));
}

// --- head hit target: project the middle of her skull to canvas pixels, with a
// radius from her head size in world units (the desktop's method). ---
const _headWorld = new THREE.Vector3();
const _headUp = new THREE.Vector3();
const _headQuat = new THREE.Quaternion();
const headScreens = { x: 0, y: 0, r: 0, visible: false };

function updateHeadScreen() {
  const hs = headScreens;
  hs.visible = false;
  if (!headNode || !vrm) return;
  camera.updateMatrixWorld();
  headNode.getWorldPosition(_headWorld);
  headNode.getWorldQuaternion(_headQuat);
  _headUp.set(0, 1, 0).applyQuaternion(_headQuat);
  const scale = poseRig ? poseRig.bodyScale : 1;
  const center = _headWorld.clone().addScaledVector(_headUp, 0.085 * scale);
  const proj = center.clone().project(camera);
  hs.x = (proj.x * 0.5 + 0.5) * canvas.clientWidth;
  hs.y = (-proj.y * 0.5 + 0.5) * canvas.clientHeight;
  hs.visible = proj.z > -1 && proj.z < 1;
  if (!hs.visible) return;
  // Projected size of a 0.15-unit radius in the world.
  const depth = -center.clone().applyMatrix4(camera.matrixWorldInverse).z;
  const tanHalf = Math.tan((camera.fov * Math.PI) / 360);
  const pxPerUnit = (canvas.clientHeight * 0.5) / (Math.max(depth, 0.1) * tanHalf);
  hs.r = Math.max(0.15 * scale * pxPerUnit, 20 * (canvas.clientWidth / 420));
}

function headHit(x, y) {
  if (!headScreens.visible) return false;
  const dx = x - headScreens.x;
  const dy = y - headScreens.y;
  return dx * dx + dy * dy <= headScreens.r * headScreens.r;
}

canvas.style.touchAction = 'none'; // we own the gesture; no browser panning or zooming
canvas.addEventListener('pointerdown', (e) => {
  if (!orbitMode || orbitDragKind) return;
  // Near her head = turn the head; anywhere else = rotate the whole model.
  orbitDragKind = headHit(e.clientX, e.clientY) ? 'head' : 'body';
  orbitDragX = e.clientX;
  orbitDragY = e.clientY;
  try { canvas.setPointerCapture(e.pointerId); } catch (err) { /* older WebView */ }
  log('orbit drag start (' + orbitDragKind + ')');
});
canvas.addEventListener('pointermove', (e) => {
  if (!orbitDragKind) return;
  const dx = e.clientX - orbitDragX;
  const dy = e.clientY - orbitDragY;
  orbitDragX = e.clientX;
  orbitDragY = e.clientY;
  const width = Math.max(1, canvas.clientWidth);
  if (orbitDragKind === 'body') {
    // Dragging right turns her toward the right; a full screen width is a half turn.
    if (dx) orbitTargetYaw += dx * (Math.PI / width);
  } else {
    // Head drag: horizontal = turn left/right, vertical = tilt up/down, with
    // human neck limits applied to the target.
    const sens = 2.1 / width;
    const c = clampHeadRotation(headTargetYaw + dx * sens, headTargetPitch + dy * sens);
    headTargetYaw = c[0];
    headTargetPitch = c[1];
  }
  if (e.cancelable) e.preventDefault();
});
function orbitEnd() {
  if (!orbitDragKind) return;
  const wasKind = orbitDragKind;
  orbitDragKind = null;
  persistOrbit();
  const deg = Math.round(THREE.MathUtils.radToDeg(wasKind === 'body' ? orbitTargetYaw : headTargetYaw));
  log('orbit drag end (' + wasKind + ' ' + deg + '°)');
}
canvas.addEventListener('pointerup', orbitEnd);
canvas.addEventListener('pointercancel', orbitEnd);

// ---- model ---------------------------------------------------------------

const loader = new GLTFLoader();
loader.register((parser) => new VRMLoaderPlugin(parser));

log('loading ' + MODEL_URL);
loader.load(
  MODEL_URL,
  (gltf) => onLoaded(gltf),
  (event) => {
    if (!event || !event.total) return;
    const pct = Math.min(99, Math.round((event.loaded / event.total) * 100));
    setNote('Loading avatar — ' + pct + '%');
  },
  (err) => {
    log('load failed: ' + (err && err.message));
    setNote('The avatar file could not be loaded.');
    sendFailed('load failed: ' + ((err && err.message) || err));
  },
);

function onLoaded(gltf) {
  try {
    vrm = gltf.userData.vrm;
    if (!vrm) {
      setNote('That file is not a VRM avatar.');
      sendFailed('no VRM data in file');
      return;
    }

    // Merges repeated joints and drops vertices nothing references. On an exported
    // character this trims real memory and draw cost.
    try { VRMUtils.removeUnnecessaryVertices(gltf.scene); } catch (e) { log('removeUnnecessaryVertices: ' + e.message); }
    try { VRMUtils.combineSkeletons(gltf.scene); } catch (e) { log('combineSkeletons: ' + e.message); }

    // VRM 0.x characters are authored facing -Z (away from a camera at +Z), which is why
    // the back of the head is what greets you otherwise. VRM 1.0 is already forward.
    try {
      if (!vrm.meta || vrm.meta.metaVersion !== '1') VRMUtils.rotateVRM0(vrm);
    } catch (e) { log('rotateVRM0: ' + e.message); }

    vrm.scene.traverse((o) => {
      // Skinned bounds are computed from the rest pose; morphing the face can push a
      // mesh outside it and make it vanish at the edge of the frame.
      if (o.isMesh || o.isSkinnedMesh) o.frustumCulled = false;
    });

    scene.add(vrm.scene);
    const ex = vrm.expressionManager;
    const names = expressionNames(ex);
    for (const v of VISEMES) exprNames[v] = pickName(names, [v, v.toUpperCase(), v[0], v[0].toUpperCase()]);
    exprNames.blink = pickName(names, ['blink', 'Blink', 'blinkClose']);

    // Map the mood expressions the same way — tolerate case/spelling variants per model.
    moodNames.neutral = pickName(names, ['neutral', 'Neutral']);
    moodNames.happy = pickName(names, ['happy', 'Happy']);
    moodNames.relaxed = pickName(names, ['relaxed', 'Relaxed']);
    moodNames.sad = pickName(names, ['sad', 'Sad']);
    moodNames.angry = pickName(names, ['angry', 'Angry']);
    moodNames.surprised = pickName(names, ['surprised', 'Surprised', 'surprise']);
    applyMood(); // warm baseline the moment she appears

    headNode = vrm.humanoid && vrm.humanoid.getNormalizedBoneNode('head');
    chestNode = vrm.humanoid && (vrm.humanoid.getNormalizedBoneNode('upperChest')
      || vrm.humanoid.getNormalizedBoneNode('chest')
      || vrm.humanoid.getNormalizedBoneNode('spine'));
    baseHead = headNode ? headNode.quaternion.clone() : null;
    baseChest = chestNode ? chestNode.quaternion.clone() : null;

    baseSceneYaw = vrm.scene.rotation.y;
    restArms(vrm);

    // Pose rig: built from this VRM's own bones, defensively. A failure leaves
    // poseRig null and she behaves exactly as before poses existed.
    try { setupPoses(vrm); } catch (e) { poseRig = null; log('pose rig failed: ' + e.message); }

    // Assistant is a chibi (head bone at ~1.0m, head top ~1.53m): the phone's head-bone framing
    // makes that giant head fill the whole screen. Frame it by its bounding-box centre and pull
    // the camera back so it sits at the same screen proportion as the rest of the cast.
    try {
      const metaEarly = String((vrm.meta && (vrm.meta.title || vrm.meta.name)) || '');
      if (/assistant/i.test(metaEarly)) {
        const box = new THREE.Box3().setFromObject(vrm.scene);
        const cen = box.getCenter(new THREE.Vector3());
        avatarExtentMul = 1.85;
        avatarCenterY = cen.y;
        log('assistant framing: extentMul=' + avatarExtentMul + ' centerY=' + cen.y.toFixed(2) + ' top=' + box.max.y.toFixed(2));
      }
    } catch (e) { log('assistant framing: ' + e.message); }
    frameCamera();
    vrm.update(0);
    renderer.render(scene, camera);

    setNote('');
    startLoop();

    const meta = (vrm.meta && (vrm.meta.title || vrm.meta.name)) || 'avatar';
    log('avatar ready: ' + meta + ' · textures shrunk ' + shrunkTextures
      + ' · expressions [' + names.join(', ') + ']'
      + ' · lip [' + VISEMES.map((v) => v + '=' + exprNames[v]).join(', ') + ']');
    sendReady({
      name: String(meta),
      expressions: names,
      visemes: VISEMES.filter((v) => exprNames[v]),
      texturesCapped: shrunkTextures,
    });
  } catch (err) {
    log('setup failed: ' + err.message);
    setNote('The avatar could not be prepared.');
    sendFailed('setup failed: ' + err.message);
  }
}

/** Expression names, tolerating the small API differences between three-vrm majors. */
function expressionNames(manager) {
  if (!manager) return [];
  try {
    if (manager.expressionMap && typeof manager.expressionMap.keys === 'function') {
      return Array.from(manager.expressionMap.keys());
    }
  } catch (e) { /* fall through */ }
  const list = manager.expressions;
  if (Array.isArray(list)) {
    return list.map((e) => e.expressionName || e.name).filter(Boolean);
  }
  return [];
}

function pickName(names, candidates) {
  for (const c of candidates) {
    if (names.includes(c)) return c;
  }
  return null;
}

/** Writes mood expression weights: the current mood at moodWeight, every other mood at 0
 *  (so moods don't stack up as you click through them - the face actually switches). */
function applyMood() {
  if (!vrm || !vrm.expressionManager) return;
  for (const key of MOODS) {
    const name = moodNames[key];
    if (!name) continue;
    vrm.expressionManager.setValue(name, key === currentMood ? moodWeight : 0);
  }
}

/**
 * Brings the arms down to a natural A-pose at load — but ONLY when they need it.
 *
 * The old version blindly multiplied every model's upper-arm rest rotation by
 * ±0.95 rad, assuming every VRM arrives in a T-pose. Models exported with arms
 * already lowered (Lily, in her shorts, wearing her own rest pose) got
 * double-rotated — and "lowered" 0.95 rad further reads as arms stuck UP. So now
 * we measure first:
 *   1. how far does the arm actually point down? (0 = horizontal T-pose)
 *   2. already lowered (~17°+)? leave the model's own arms completely alone;
 *   3. otherwise apply the classic drop — and VERIFY. If this model's bone axes
 *      run opposite to Lily's, the rotation raises the arms instead: cancel it
 *      exactly (same-axis rotations add) and retry mirrored.
 * Every decision is logged, so logcat stays the eyes for the next unusual model.
 */
function restArms(avatar) {
  if (!avatar.humanoid) return;
  const upperOf = (side) => avatar.humanoid.getNormalizedBoneNode(side + 'UpperArm');
  const lowerOf = (side) => avatar.humanoid.getNormalizedBoneNode(side + 'LowerArm');

  // How far the arm points downward, in radians: 0 = horizontal (T-pose),
  // bigger = more lowered, negative = raised.
  const measure = (side) => {
    const upper = upperOf(side), lower = lowerOf(side);
    if (!upper || !lower) return null;
    avatar.scene.updateMatrixWorld(true);
    const p1 = new THREE.Vector3(); upper.getWorldPosition(p1);
    const p2 = new THREE.Vector3(); lower.getWorldPosition(p2);
    const dir = p2.sub(p1);
    if (dir.lengthSq() < 1e-8) return null;
    dir.normalize();
    return Math.atan2(-dir.y, Math.hypot(dir.x, dir.z));
  };

  const d0 = measure('left');
  if (d0 === null) return;
  if (d0 > 0.3) {
    log('restArms: arms already down (drop=' + d0.toFixed(2) + ') - keeping the model\'s own rest');
    return;
  }

  const applyDrop = (sign) => {
    const l = upperOf('left'), r = upperOf('right');
    if (l) l.quaternion.multiply(new THREE.Quaternion().setFromEuler(new THREE.Euler(0, 0, sign * 0.95)));
    if (r) r.quaternion.multiply(new THREE.Quaternion().setFromEuler(new THREE.Euler(0, 0, -sign * 0.95)));
    avatar.scene.updateMatrixWorld(true);
  };

  applyDrop(1);
  const d1 = measure('left');
  if (d1 !== null && d1 < d0) {
    // The classic rotation went the wrong way on this rig (bone axes differ):
    // cancel it exactly, then retry mirrored.
    applyDrop(-1);
    applyDrop(-1);
    const d2 = measure('left');
    log('restArms: mirrored the drop (drop ' + d0.toFixed(2) + ' -> ' + (d2 === null ? '?' : d2.toFixed(2)) + ')');
  } else {
    log('restArms: dropped arms (drop ' + d0.toFixed(2) + ' -> ' + (d1 === null ? '?' : d1.toFixed(2)) + ')');
  }
}

/**
 * Frames head and shoulders. The panel is wide and short, so the vertical extent is what
 * matters: head crown at the top, chest at the bottom. Deriving it from the head bone
 * keeps tall and short avatars framed the same way.
 */
function frameCamera() {
  vrm.scene.updateMatrixWorld(true);
  const head = new THREE.Vector3();
  if (headNode) headNode.getWorldPosition(head); else head.set(0, 1.45, 0);
  baseHeadY = head.y;
  placeCamera();
}

/** Applies the manual pan/zoom on top of the bone-derived default framing. */
function placeCamera() {
  const extent = (BASE_EXTENT * avatarExtentMul) / viewZoom;
  const dx = viewPanX * extent;
  const dy = viewPanY * extent;

  // Pose framing, blended by pose weight so transitions glide:
  //  - offsets (sit/think): how far her head drops + a distance scale
  //  - absolute camera (lounge): the projection solver's world-space fit
  let poseY = 0;
  let poseDist = 0;
  let wSum = 0;
  let absW = 0, absX = 0, absY = 0, absDist = 0;
  if (poseRig) {
    for (const p of POSE_KEYS) {
      const w = poseWeights[p];
      if (w <= 0.0005) continue;
      wSum += w;
      poseY += poseCamY[p] * w;
      poseDist += poseCamDist[p] * w;
      const ab = poseCamAbs[p];
      if (ab) { absW += w; absX += ab.x * w; absY += ab.y * w; absDist += ab.dist * w; }
    }
    poseDist = wSum > 1e-4 ? poseDist / wSum : 1;
    if (absW > 1e-4) { absX /= absW; absY /= absW; absDist /= absW; }
    if (absW > 1) absW = 1;
  }

  // Default frame: crown to upper thigh, with a little headroom above the hair.
  // Legs are allowed to fall out of frame; a cropped crown is not. The absolute
  // (lounge) camera cross-fades in as its pose weight rises.
  const tx = (-dx) * (1 - absW) + absX * absW;
  const baseTargetY = avatarCenterY != null ? (avatarCenterY + dy + poseY * 0.35) : (baseHeadY - 0.18 + dy + poseY);
  const ty = baseTargetY * (1 - absW) + absY * absW;
  const baseDist = (extent / (2 * Math.tan(THREE.MathUtils.degToRad(camera.fov) / 2))) * poseDist;
  const dist = baseDist * (1 - absW) + absDist * absW;

  camera.position.set(tx + 0.04, ty + 0.02, dist);
  camera.lookAt(tx, ty, 0);
  camera.updateProjectionMatrix();
}

// ---- animation -----------------------------------------------------------

function startLoop() {
  if (running) return;
  running = true;
  lastFrame = performance.now();
  requestAnimationFrame(frame);
}

function stopLoop() {
  running = false;
}

function frame(now) {
  if (!running) return;
  requestAnimationFrame(frame);

  // Real elapsed time, independent of whether this pass draws. `fpsClock` must count the
  // skipped passes too, otherwise a capped renderer reports the display rate instead of
  // its actual rate.
  const rawDt = Math.min(0.25, Math.max(0.001, (now - lastFrame) / 1000));
  lastFrame = now;
  fpsClock += rawDt;

  // Capping the rate here skips the whole scene update, not just the draw: on a phone the
  // blink/viseme work and the GPU submit are what cost power.
  if (fpsCap > 0) {
    frameAccum += rawDt;
    const interval = 1 / fpsCap;
    if (frameAccum < interval) return;
    frameAccum = Math.min(frameAccum - interval, interval);
  }

  const dt = Math.min(0.05, rawDt);
  elapsed += dt;

  updatePose(dt);           // pose weights + bones (no-op until the rig is built)
  updateAmbientState(dt);   // schedulers, oscillators, glance state
  animateBody(elapsed);     // head/chest sway + glances compose on top of the pose
  applyAmbient(elapsed);    // ambient bone deltas — multiplicative, after base writes
  animateBlink(dt);
  animateMouth(dt);

  if (vrm) {
    applyOrbit(rawDt); // eased body yaw + head turn, then the scene rotation
    if (orbitMode) updateHeadScreen(); // the head hit target follows her on screen
    vrm.update(dt);
  }
  renderer.render(scene, camera);

  frames++;
  if (fpsClock >= 5) {
    log('fps ' + (frames / fpsClock).toFixed(1) + (fpsCap > 0 ? '/' + fpsCap : '')
      + ' · tris ' + renderer.info.render.triangles
      + ' · textures ' + renderer.info.memory.textures);
    frames = 0;
    fpsClock = 0;
  }
}

/**
 * Idle sway plus a small nod while talking. Rotating the normalised head bone rather than
 * the raw one keeps this valid regardless of how the exporter set up the rest pose.
 */
function animateBody(t) {
  if (!headNode || !baseHead) return;
  const talk = speaking ? 1 : 0.35;

  // The pose owns the head/chest baseline once the rig is up; the sway composes
  // on top, so she keeps her little life in every pose.
  const headBase = (poseRig && poseRig.out.head) || baseHead;
  const e = _euler.set(
    0.018 * Math.sin(t * 1.15) + talk * 0.020 * Math.sin(t * 7.2) + glancePitch,
    0.030 * Math.sin(t * 0.55) + talk * 0.010 * Math.sin(t * 1.7) + glanceYaw,
    0.012 * Math.sin(t * 0.85),
  );
  headNode.quaternion.copy(headBase).multiply(_quat.setFromEuler(e));
  // The user's head turn (orbiting mode) rides on top of pose + sway, exactly
  // like the desktop's — it was clamped to neck limits when it was set.
  if (headYaw !== 0 || headPitch !== 0) headNode.quaternion.multiply(headRotationQuat());

  if (chestNode && baseChest) {
    const chestBase = (poseRig && poseRig.out.chest) || baseChest;
    const ce = _euler2.set(0.006 * Math.sin(t * 1.15), 0, 0.008 * Math.sin(t * 0.7));
    chestNode.quaternion.copy(chestBase).multiply(_quat2.setFromEuler(ce));
  }
}

const _euler = new THREE.Euler();
const _euler2 = new THREE.Euler();
const _quat = new THREE.Quaternion();
const _quat2 = new THREE.Quaternion();

function animateBlink(dt) {
  if (!exprNames.blink || !vrm || !vrm.expressionManager) return;
  blinkClock += dt;

  let w = 0;
  const span = 0.13;
  if (blinkClock >= blinkAt) {
    const p = (blinkClock - blinkAt) / span;
    if (p >= 1) {
      blinkClock = 0;
      blinkAt = 2.4 + Math.random() * 4.0;
    } else {
      w = Math.sin(Math.PI * p);
    }
  }
  vrm.expressionManager.setValue(exprNames.blink, w);
}

/**
 * Viseme clock. Speech has no audio signal to follow, so syllables are emulated at a
 * conversational 6-9 Hz: pick a vowel shape, hold it briefly, occasionally close for a
 * consonant. Weights are smoothed instead of snapped, which is what separates "talking"
 * from "flapping".
 */
function animateMouth(dt) {
  if (!vrm || !vrm.expressionManager) return;

  if (speaking) {
    mouthClock -= dt;
    if (mouthClock <= 0) {
      // Occasionally shut the mouth: plosives and gaps between words.
      if (Math.random() < 0.14) {
        for (const v of VISEMES) targets[v] = 0;
        mouthClock = 0.045 + Math.random() * 0.035;
      } else {
        hotViseme = VISEMES[visemePick()];
        hotAmp = 0.45 + Math.random() * 0.45;
        for (const v of VISEMES) targets[v] = v === hotViseme ? hotAmp : 0;
        mouthClock = 0.09 + Math.random() * 0.08;
      }
    }
    syllablePhase += dt * 9.0;
  } else {
    for (const v of VISEMES) targets[v] = 0;
  }

  const k = 1 - Math.exp(-dt * 22);
  for (const v of VISEMES) {
    weights[v] += (targets[v] - weights[v]) * k;
    const name = exprNames[v];
    if (name) {
      const wobble = speaking && v === hotViseme ? 0.88 + 0.12 * Math.sin(syllablePhase) : 1;
      vrm.expressionManager.setValue(name, Math.min(1, weights[v] * wobble));
    }
  }

  // Lounge cat-stretch yawn: a soft open mouth when she's not speaking.
  if (!speaking && vrm && vrm.expressionManager && exprNames.aa) {
    const y = ambient.lounge.yawnOpen;
    if (y > 0.05) {
      vrm.expressionManager.setValue(exprNames.aa, Math.min(1, Math.max(weights.aa, y * 0.85)));
    }
  }

  // Safety: if an engine never reports the end of an utterance, the mouth must not stay
  // open forever.
  if (speaking && performance.now() - startedAt > 180000) speaking = false;
}

/** `aa` dominates natural English, with `oh`/`ee` for shape variety. */
function visemePick() {
  const r = Math.random();
  if (r < 0.38) return 0;        // aa
  if (r < 0.58) return 4;        // oh
  if (r < 0.74) return 1;        // ih
  if (r < 0.88) return 2;        // ou
  return 3;                      // ee
}
