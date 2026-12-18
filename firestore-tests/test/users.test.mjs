// users/{uid} + usernames/{username}
import { describe, it, before, beforeEach, after } from 'node:test';
import {
  setupEnv, db, seed, seedUsers, userDoc, memberDoc, groupDoc, assertSucceeds, assertFails, FV,
  ALICE, BOB, CARL, ADMIN, DEMO,
} from './helpers.mjs';

let env;
before(async () => { env = await setupEnv(); });
after(async () => { await env.cleanup(); });
beforeEach(async () => {
  await env.clearFirestore();
  await seedUsers(env);
  await seed(env, async (f) => {
    await f.doc('groups/g2').set(groupDoc('g2'));
    await f.doc(`usernames/${ALICE}`).set({ uid: ALICE });
    await f.doc(`usernames/${BOB}`).set({ uid: BOB });
  });
});

describe('users: read', () => {
  it('anonymous cannot read a profile', async () => {
    await assertFails(db(env, null).doc(`users/${BOB}`).get());
  });
  it('member reads another profile', async () => {
    await assertSucceeds(db(env, ALICE).doc(`users/${BOB}`).get());
  });
  it('member runs the username prefix search (orderBy username)', async () => {
    await assertSucceeds(db(env, ALICE).collection('users').orderBy('username').startAt('b').endAt('b').limit(20).get());
  });
  it('admin dashboard lists users (limit, AdminRepo)', async () => {
    await assertSucceeds(db(env, ADMIN).collection('users').limit(500).get());
  });
  it('banned member can still read', async () => {
    await assertSucceeds(db(env, CARL).doc(`users/${ALICE}`).get());
  });
});

describe('users: create', () => {
  it('sign-up: own profile, MEMBER, groupIds empty', async () => {
    await assertSucceeds(db(env, 'dave').doc('users/dave').set(userDoc('dave')));
  });
  it('cannot self-promote ADMIN at sign-up', async () => {
    await assertFails(db(env, 'dave').doc('users/dave').set(userDoc('dave', { role: 'ADMIN' })));
  });
  it('cannot create a banned=true / foreign profile', async () => {
    await assertFails(db(env, 'dave').doc('users/dave').set(userDoc('dave', { banned: true })));
    await assertFails(db(env, 'dave').doc('users/erin').set(userDoc('erin')));
  });
  it('cannot create a profile already listing groups (would open GROUPS events)', async () => {
    await assertFails(db(env, 'dave').doc('users/dave').set(userDoc('dave', { groupIds: ['g2'] })));
  });
  it('admin account (by e-mail) creates its own ADMIN profile', async () => {
    await env.withSecurityRulesDisabled((c) => c.firestore().doc(`users/${ADMIN}`).delete());
    await assertSucceeds(db(env, ADMIN).doc(`users/${ADMIN}`).set(userDoc(ADMIN)));
  });
  it('AuthRepo transaction: reserve username + create profile', async () => {
    const f = db(env, 'dave');
    await assertSucceeds(f.runTransaction(async (tx) => {
      await tx.get(f.doc('usernames/dave'));
      tx.set(f.doc('usernames/dave'), { uid: 'dave' });
      tx.set(f.doc('users/dave'), userDoc('dave'));
    }));
  });
  it('anonymous cannot create', async () => {
    await assertFails(db(env, null).doc('users/x').set(userDoc('x')));
  });
});

describe('users: update', () => {
  it('member edits own profile fields', async () => {
    await assertSucceeds(db(env, ALICE).doc(`users/${ALICE}`).update({ displayName: 'Alice B', bio: 'GTI', updatedAt: 2 }));
  });
  it('member cannot give itself ADMIN or unban itself', async () => {
    await assertFails(db(env, ALICE).doc(`users/${ALICE}`).update({ role: 'ADMIN' }));
    await assertFails(db(env, CARL).doc(`users/${CARL}`).update({ banned: false }));
  });
  it('banned member cannot edit its profile', async () => {
    await assertFails(db(env, CARL).doc(`users/${CARL}`).update({ bio: 'x' }));
  });
  it('member cannot edit someone else', async () => {
    await assertFails(db(env, ALICE).doc(`users/${BOB}`).update({ bio: 'x' }));
  });
  it('groupIds grows only with a membership doc in the same batch', async () => {
    const f = db(env, ALICE);
    await assertFails(f.doc(`users/${ALICE}`).update({ groupIds: FV.arrayUnion('g2') }));
    const b = f.batch();
    b.update(f.doc('groups/g2'), { memberIds: FV.arrayUnion(ALICE), memberCount: FV.increment(1), updatedAt: 2 });
    b.set(f.doc(`groups/g2/members/${ALICE}`), memberDoc('MEMBER'));
    b.update(f.doc(`users/${ALICE}`), { groupIds: FV.arrayUnion('g2') });
    await assertSucceeds(b.commit());
  });
  it('groupIds can shrink (leave)', async () => {
    await assertSucceeds(db(env, ALICE).doc(`users/${ALICE}`).update({ groupIds: FV.arrayRemove('g3') }));
  });
  it('admin bans / unbans a user (banned + updatedAt only)', async () => {
    await assertSucceeds(db(env, ADMIN).doc(`users/${BOB}`).update({ banned: true, updatedAt: 2 }));
    await assertSucceeds(db(env, ADMIN).doc(`users/${CARL}`).update({ banned: false, updatedAt: 2 }));
  });
  it('admin cannot change other fields of a user (role)', async () => {
    await assertFails(db(env, ADMIN).doc(`users/${BOB}`).update({ role: 'ADMIN' }));
  });
  it('member cannot ban', async () => {
    await assertFails(db(env, ALICE).doc(`users/${BOB}`).update({ banned: true, updatedAt: 2 }));
  });
  it('nobody deletes a profile', async () => {
    await assertFails(db(env, ALICE).doc(`users/${ALICE}`).delete());
    await assertFails(db(env, ADMIN).doc(`users/${BOB}`).delete());
  });
});

describe('users: demo seeding', () => {
  it('demo account creates demo_ friends (with groupIds)', async () => {
    await assertSucceeds(db(env, DEMO).doc('users/demo_friend_1').set(userDoc('demo_friend_1', { groupIds: ['demo_group_1'] })));
  });
  it('a normal member cannot create demo_ users', async () => {
    await assertFails(db(env, ALICE).doc('users/demo_friend_1').set(userDoc('demo_friend_1')));
  });
  it('a banned demo account cannot seed', async () => {
    await seed(env, (f) => f.doc(`users/${DEMO}`).update({ banned: true }));
    await assertFails(db(env, DEMO).doc('users/demo_friend_1').set(userDoc('demo_friend_1')));
  });
});

describe('usernames', () => {
  it('anonymous cannot read', async () => {
    await assertFails(db(env, null).doc(`usernames/${ALICE}`).get());
  });
  it('member reads (uniqueness check)', async () => {
    await assertSucceeds(db(env, BOB).doc(`usernames/${ALICE}`).get());
  });
  it('reserve my own name only', async () => {
    await assertSucceeds(db(env, 'dave').doc('usernames/dave').set({ uid: 'dave' }));
    await assertFails(db(env, 'dave').doc('usernames/erin').set({ uid: 'erin' }));
  });
  it('banned user cannot reserve, rewrite or release a username', async () => {
    await assertFails(db(env, CARL).doc('usernames/carl2').set({ uid: CARL }));
    await seed(env, (f) => f.doc(`usernames/${CARL}`).set({ uid: CARL }));
    await assertFails(db(env, CARL).doc(`usernames/${CARL}`).set({ uid: CARL }));
    await assertFails(db(env, CARL).doc(`usernames/${CARL}`).delete());
  });
  it('re-setting my own reservation is allowed, stealing is not', async () => {
    await assertSucceeds(db(env, ALICE).doc(`usernames/${ALICE}`).set({ uid: ALICE }));
    await assertFails(db(env, ALICE).doc(`usernames/${BOB}`).set({ uid: ALICE }));
    await assertFails(db(env, ALICE).doc(`usernames/${ALICE}`).set({ uid: BOB }));
  });
  it('delete only my own', async () => {
    await assertFails(db(env, ALICE).doc(`usernames/${BOB}`).delete());
    await assertSucceeds(db(env, ALICE).doc(`usernames/${ALICE}`).delete());
  });
  it('demo account reserves demo_ usernames', async () => {
    await assertSucceeds(db(env, DEMO).doc('usernames/yassine').set({ uid: 'demo_friend_1' }));
    await assertFails(db(env, ALICE).doc('usernames/yassine').set({ uid: 'demo_friend_1' }));
  });
});
