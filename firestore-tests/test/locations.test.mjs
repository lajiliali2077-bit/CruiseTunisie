// locations/{uid}: audience = friends ∪ group co-members
import { describe, it, before, beforeEach, after } from 'node:test';
import { setupEnv, db, seed, seedUsers, assertSucceeds, assertFails, FV, ALICE, BOB, CARL, ADMIN, DEMO } from './helpers.mjs';

let env;
before(async () => { env = await setupEnv(); });
after(async () => { await env.cleanup(); });
beforeEach(async () => {
  await env.clearFirestore();
  await seedUsers(env);
  await seed(env, async (f) => {
    await f.doc(`locations/${BOB}`).set({ lat: 36.8, lng: 10.1, speedKmh: null, displayName: 'Bob', avatarUrl: null, updatedAt: 1, audience: [ALICE] });
    await f.doc(`locations/${CARL}`).set({ lat: 36.8, lng: 10.1, speedKmh: null, displayName: 'Carl', avatarUrl: null, updatedAt: 1, audience: [ALICE] });
    await f.doc('locations/demo_friend_1').set({ lat: 36.8, lng: 10.1, speedKmh: 0, displayName: 'Yassine', avatarUrl: null, updatedAt: 1, audience: [ALICE] });
  });
});

const pos = (audience) => ({ lat: 36.7, lng: 10.2, speedKmh: 30, displayName: 'x', avatarUrl: null, updatedAt: 2, ...(audience ? { audience } : {}) });

describe('locations', () => {
  it('member shares its own position (merge, with audience)', async () => {
    await assertSucceeds(db(env, ALICE).doc(`locations/${ALICE}`).set(pos([BOB]), { merge: true }));
    await assertSucceeds(db(env, ALICE).doc(`locations/${ALICE}`).set(pos(), { merge: true }));
  });
  it('cannot write someone else position', async () => {
    await assertFails(db(env, ALICE).doc(`locations/${BOB}`).set(pos([ALICE]), { merge: true }));
  });
  it('banned member cannot share', async () => {
    await assertFails(db(env, CARL).doc(`locations/${CARL}`).set(pos([ALICE]), { merge: true }));
  });
  it('audience member reads; others cannot', async () => {
    await assertSucceeds(db(env, ALICE).doc(`locations/${BOB}`).get());
    await assertFails(db(env, ADMIN).doc(`locations/${BOB}`).get());
    await assertFails(db(env, null).doc(`locations/${BOB}`).get());
  });
  it('owner reads its own doc; missing doc get allowed', async () => {
    await assertSucceeds(db(env, BOB).doc(`locations/${BOB}`).get());
    await assertSucceeds(db(env, BOB).doc('locations/nobody').get());
  });
  it('list: audience array-contains me (app query) only', async () => {
    const snap = await assertSucceeds(db(env, ALICE).collection('locations').where('audience', 'array-contains', ALICE).get());
    if (snap.size !== 3) throw new Error(`expected 3, got ${snap.size}`);
    await assertFails(db(env, ALICE).collection('locations').get());
    await assertFails(db(env, ADMIN).collection('locations').get());
  });
  it('ghost mode: delete my own position (even banned), never another', async () => {
    await assertSucceeds(db(env, CARL).doc(`locations/${CARL}`).delete());
    await assertFails(db(env, ALICE).doc(`locations/${BOB}`).delete());
  });
  it('demo account: merge write that only ADDS itself to a demo audience', async () => {
    const f = db(env, DEMO);
    await assertSucceeds(f.doc('locations/demo_friend_1').set({ ...pos(), audience: FV.arrayUnion(DEMO) }, { merge: true }));
    await assertSucceeds(f.doc('locations/demo_friend_2').set({ ...pos(), audience: FV.arrayUnion(DEMO) }, { merge: true }));
    await assertFails(f.doc('locations/demo_friend_1').update({ audience: [DEMO] }));
    await assertFails(f.doc('locations/demo_friend_1').update({ audience: FV.arrayUnion(BOB) }));
  });
  it('a normal member cannot touch demo_ positions', async () => {
    await assertFails(db(env, ALICE).doc('locations/demo_friend_1').set({ ...pos(), audience: FV.arrayUnion(ALICE) }, { merge: true }));
  });
});
