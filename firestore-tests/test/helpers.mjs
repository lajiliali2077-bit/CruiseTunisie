// Shared fixtures for the Firestore rules tests (SPEC §4, phase 8).
import { readFileSync } from 'node:fs';
import { initializeTestEnvironment } from '@firebase/rules-unit-testing';
import firebase from 'firebase/compat/app';
import 'firebase/compat/firestore';

export { assertSucceeds, assertFails } from '@firebase/rules-unit-testing';
export const FV = firebase.firestore.FieldValue;

export const ADMIN_EMAIL = 'admin@cruisetunisie.tn';
export const DEMO_EMAIL = 'membre@cruisetunisie.tn';

// Roles: alice / bob = members, carl = banned member, admin1 = admin (by e-mail), membre1 = demo member account.
export const ALICE = 'alice';
export const BOB = 'bob';
export const CARL = 'carl';
export const ADMIN = 'admin1';
export const DEMO = 'membre1';

const EMAILS = {
  [ALICE]: 'alice@test.tn',
  [BOB]: 'bob@test.tn',
  [CARL]: 'carl@test.tn',
  [ADMIN]: ADMIN_EMAIL,
  [DEMO]: DEMO_EMAIL,
};

export async function setupEnv() {
  return initializeTestEnvironment({
    projectId: 'demo-cruise',
    firestore: { rules: readFileSync(process.env.RULES_FILE ?? new URL('../../firestore.rules', import.meta.url), 'utf8') },
  });
}

/** Firestore (compat) client signed in as [who]; null = anonymous. */
export function db(env, who) {
  if (!who) return env.unauthenticatedContext().firestore();
  return env.authenticatedContext(who, { email: EMAILS[who] ?? `${who}@test.tn` }).firestore();
}

/** Seeds data with the rules disabled. */
export async function seed(env, fn) {
  await env.withSecurityRulesDisabled(async (ctx) => fn(ctx.firestore()));
}

export function userDoc(uid, over = {}) {
  return {
    username: uid,
    displayName: uid,
    email: EMAILS[uid] ?? `${uid}@test.tn`,
    role: uid === ADMIN ? 'ADMIN' : 'MEMBER',
    banned: false,
    bio: '',
    car: null,
    avatarUrl: null,
    groupIds: [],
    createdAt: 1,
    updatedAt: 1,
    ...over,
  };
}

/** Standard population: alice in g1 + g3, bob owner of g1/g2/g3, carl banned (member of g1), admin, demo. */
export async function seedUsers(env) {
  await seed(env, async (f) => {
    await f.doc(`users/${ALICE}`).set(userDoc(ALICE, { groupIds: ['g1', 'g3'] }));
    await f.doc(`users/${BOB}`).set(userDoc(BOB, { groupIds: ['g1', 'g2', 'g3'] }));
    await f.doc(`users/${CARL}`).set(userDoc(CARL, { banned: true, groupIds: ['g1'] }));
    await f.doc(`users/${ADMIN}`).set(userDoc(ADMIN));
    await f.doc(`users/${DEMO}`).set(userDoc(DEMO));
  });
}

export function groupDoc(id, over = {}) {
  return {
    name: `Groupe ${id}`,
    description: '',
    coverUrl: null,
    ownerId: BOB,
    isPublic: true,
    inviteCode: `CODE${id.toUpperCase()}`.slice(0, 6),
    memberIds: [BOB],
    memberCount: 1,
    updatedAt: 1,
    ...over,
  };
}

export function memberDoc(role = 'MEMBER') {
  return { role, displayName: 'x', joinedAt: 1, updatedAt: 1 };
}

export function sortie(over = {}) {
  return {
    type: 'SORTIE',
    title: 'Sortie Hammamet',
    description: '',
    organizerId: BOB,
    organizerName: 'Bob',
    organizerPhone: null,
    visibility: 'PUBLIC',
    groupIds: [],
    startAt: 2000000000000,
    endAt: null,
    meetingPoint: { lat: 36.8, lng: 10.18, label: 'Tunis' },
    waypoints: [{ lat: 36.6, lng: 10.4, label: 'Pause', kind: 'REPOS' }],
    destination: { lat: 36.4, lng: 10.6, label: 'Hammamet' },
    routePolyline: 'abc',
    distanceKm: 62.5,
    durationMin: 55,
    capacity: 3,
    participantIds: [BOB],
    status: 'PLANNED',
    hidden: false,
    updatedAt: 1,
    ...over,
  };
}

export function carMeet(over = {}) {
  return sortie({
    type: 'CAR_MEET',
    title: 'Car meet Lac 2',
    waypoints: [],
    destination: null,
    routePolyline: null,
    distanceKm: null,
    durationMin: null,
    ...over,
  });
}

export function postDoc(over = {}) {
  return {
    authorId: ALICE,
    authorName: 'Alice',
    text: 'Salut',
    mediaUrl: null,
    mediaType: null,
    tags: ['#sortie'],
    likeCount: 0,
    commentCount: 0,
    pinned: false,
    hidden: false,
    createdAt: 1,
    updatedAt: 1,
    ...over,
  };
}
