// groups/{gid} + members + messages
import { describe, it, before, beforeEach, after } from 'node:test';
import {
  setupEnv, db, seed, seedUsers, userDoc, groupDoc, memberDoc, assertSucceeds, assertFails, FV,
  ALICE, BOB, CARL, ADMIN, DEMO,
} from './helpers.mjs';

const DAVE = 'dave';
let env;
before(async () => { env = await setupEnv(); });
after(async () => { await env.cleanup(); });
beforeEach(async () => {
  await env.clearFirestore();
  await seedUsers(env);
  // g1 (public): bob OWNER, alice MODERATOR, dave MEMBER, carl MEMBER (banned). g2 (private): bob only.
  await seed(env, async (f) => {
    await f.doc(`users/${DAVE}`).set(userDoc(DAVE, { groupIds: ['g1'] }));
    await f.doc('groups/g1').set(groupDoc('g1', { memberIds: [BOB, ALICE, DAVE, CARL], memberCount: 4 }));
    await f.doc(`groups/g1/members/${BOB}`).set(memberDoc('OWNER'));
    await f.doc(`groups/g1/members/${ALICE}`).set(memberDoc('MODERATOR'));
    await f.doc(`groups/g1/members/${DAVE}`).set(memberDoc('MEMBER'));
    await f.doc(`groups/g1/members/${CARL}`).set(memberDoc('MEMBER'));
    await f.doc('groups/g2').set(groupDoc('g2', { isPublic: false }));
    await f.doc(`groups/g2/members/${BOB}`).set(memberDoc('OWNER'));
    await f.doc('groups/g1/messages/m1').set({ senderId: DAVE, senderName: 'Dave', text: 'Salut', audioUrl: null, imageUrl: null, createdAt: 1, updatedAt: 1 });
  });
});

const msg = (senderId) => ({ senderId, senderName: senderId, text: 'Yo', audioUrl: null, imageUrl: null, createdAt: 2, updatedAt: 2 });

describe('groups: read', () => {
  it('anonymous cannot read groups', async () => {
    await assertFails(db(env, null).collection('groups').where('isPublic', '==', true).get());
  });
  it('member runs the app queries (my groups, public list, invite code)', async () => {
    const f = db(env, ALICE);
    await assertSucceeds(f.collection('groups').where('memberIds', 'array-contains', ALICE).get());
    await assertSucceeds(f.collection('groups').where('isPublic', '==', true).limit(50).get());
    await assertSucceeds(f.collection('groups').where('inviteCode', '==', 'CODEG2').limit(1).get());
  });
  it('members subcollection readable by signed-in users', async () => {
    await assertSucceeds(db(env, ALICE).collection('groups/g1/members').get());
  });
});

describe('groups: create / join / leave', () => {
  it('create: group + owner membership + users.groupIds in one batch', async () => {
    const f = db(env, ALICE);
    const b = f.batch();
    b.set(f.doc('groups/gNew'), groupDoc('gNew', { ownerId: ALICE, memberIds: [ALICE] }));
    b.set(f.doc(`groups/gNew/members/${ALICE}`), memberDoc('OWNER'));
    b.update(f.doc(`users/${ALICE}`), { groupIds: FV.arrayUnion('gNew') });
    await assertSucceeds(b.commit());
  });
  it('cannot create a group owned by someone else', async () => {
    await assertFails(db(env, ALICE).doc('groups/gX').set(groupDoc('gX', { ownerId: BOB })));
  });
  it('banned member cannot create a group', async () => {
    await assertFails(db(env, CARL).doc('groups/gX').set(groupDoc('gX', { ownerId: CARL, memberIds: [CARL] })));
  });
  const joinBatch = (f, uid, gid, { count = 1, extra = [], role = 'MEMBER' } = {}) => {
    const b = f.batch();
    b.update(f.doc(`groups/${gid}`), { memberIds: FV.arrayUnion(uid, ...extra), memberCount: FV.increment(count), updatedAt: 2 });
    b.set(f.doc(`groups/${gid}/members/${uid}`), memberDoc(role));
    b.update(f.doc(`users/${uid}`), { groupIds: FV.arrayUnion(gid) });
    return b.commit();
  };
  it('join (invite code / public): memberIds+1, my membership doc, users.groupIds', async () => {
    await assertSucceeds(joinBatch(db(env, ALICE), ALICE, 'g2'));
  });
  it('join cannot add another user, skip the counter or claim OWNER', async () => {
    await assertFails(joinBatch(db(env, ALICE), ALICE, 'g2', { extra: [ADMIN], count: 2 }));
    await assertFails(joinBatch(db(env, ALICE), ALICE, 'g2', { count: 2 }));
    await assertFails(joinBatch(db(env, ALICE), ALICE, 'g2', { role: 'OWNER' }));
  });
  it('banned user cannot create a lone membership doc', async () => {
    await assertFails(db(env, CARL).doc(`groups/g2/members/${CARL}`).set(memberDoc('MEMBER')));
  });
  it('banned member cannot join', async () => {
    await assertFails(joinBatch(db(env, CARL), CARL, 'g2'));
  });
  it('leave: memberIds-1, delete my membership, users.groupIds shrinks', async () => {
    const f = db(env, DAVE);
    const b = f.batch();
    b.update(f.doc('groups/g1'), { memberIds: FV.arrayRemove(DAVE), memberCount: FV.increment(-1), updatedAt: 2 });
    b.delete(f.doc(`groups/g1/members/${DAVE}`));
    b.update(f.doc(`users/${DAVE}`), { groupIds: FV.arrayRemove('g1') });
    await assertSucceeds(b.commit());
  });
  it('banned member cannot leave (read-only)', async () => {
    const f = db(env, CARL);
    await assertFails(f.doc(`groups/g1/members/${CARL}`).delete());
  });
});

describe('groups: management', () => {
  it('owner and admin edit the group', async () => {
    await assertSucceeds(db(env, BOB).doc('groups/g1').update({ name: 'Nouveau', updatedAt: 2 }));
    await assertSucceeds(db(env, ADMIN).doc('groups/g1').update({ name: 'Admin', updatedAt: 4 }));
  });
  it('moderator cannot edit group fields or change ownerId', async () => {
    await assertFails(db(env, ALICE).doc('groups/g1').update({ description: 'Desc', updatedAt: 3 }));
    await assertFails(db(env, ALICE).doc('groups/g1').update({ ownerId: ALICE, updatedAt: 3 }));
    // Even hidden inside a legitimate removal batch.
    const f = db(env, ALICE);
    const b = f.batch();
    b.delete(f.doc(`groups/g1/members/${DAVE}`));
    b.update(f.doc('groups/g1'), { ownerId: ALICE, memberIds: FV.arrayRemove(DAVE), memberCount: FV.increment(-1), updatedAt: 2 });
    await assertFails(b.commit());
  });
  it('moderator removes a MEMBER (membership doc + memberIds in one batch)', async () => {
    const f = db(env, ALICE);
    const b = f.batch();
    b.delete(f.doc(`groups/g1/members/${DAVE}`));
    b.update(f.doc('groups/g1'), { memberIds: FV.arrayRemove(DAVE), memberCount: FV.increment(-1), updatedAt: 2 });
    await assertSucceeds(b.commit());
  });
  it('moderator cannot remove the owner (membership doc or memberIds)', async () => {
    await assertFails(db(env, ALICE).doc(`groups/g1/members/${BOB}`).delete());
    await assertFails(db(env, ALICE).doc('groups/g1').update({ memberIds: FV.arrayRemove(BOB), memberCount: FV.increment(-1), updatedAt: 2 }));
  });
  it('a moderator cannot remove another moderator or the owner', async () => {
    await seed(env, (f) => f.doc(`groups/g1/members/${DAVE}`).set(memberDoc('MODERATOR')));
    await assertFails(db(env, DAVE).doc(`groups/g1/members/${BOB}`).delete());
    await assertFails(db(env, DAVE).doc(`groups/g1/members/${ALICE}`).delete());
  });
  it('plain member cannot edit the group', async () => {
    await assertFails(db(env, DAVE).doc('groups/g1').update({ name: 'Pirate' }));
  });
  it('owner promotes a member to MODERATOR', async () => {
    await assertSucceeds(db(env, BOB).doc(`groups/g1/members/${DAVE}`).update({ role: 'MODERATOR', updatedAt: 2 }));
  });
  it('moderator cannot make an OWNER, member cannot promote', async () => {
    await assertFails(db(env, ALICE).doc(`groups/g1/members/${DAVE}`).update({ role: 'OWNER', updatedAt: 2 }));
    await assertFails(db(env, DAVE).doc(`groups/g1/members/${DAVE}`).update({ role: 'MODERATOR', updatedAt: 2 }));
  });
  it('owner removes a member (membership doc + memberIds in one batch)', async () => {
    const f = db(env, BOB);
    const b = f.batch();
    b.delete(f.doc(`groups/g1/members/${DAVE}`));
    b.update(f.doc('groups/g1'), { memberIds: FV.arrayRemove(DAVE), memberCount: FV.increment(-1), updatedAt: 2 });
    await assertSucceeds(b.commit());
  });
  it('plain member cannot remove another member', async () => {
    await assertFails(db(env, DAVE).doc(`groups/g1/members/${ALICE}`).delete());
  });
  it('delete group: owner or admin only', async () => {
    await assertFails(db(env, ALICE).doc('groups/g1').delete());
    await assertSucceeds(db(env, ADMIN).doc('groups/g1').delete());
    await assertSucceeds(db(env, BOB).doc('groups/g2').delete());
  });
  it('banned owner cannot delete its group', async () => {
    await seed(env, (f) => f.doc(`users/${BOB}`).update({ banned: true }));
    await assertFails(db(env, BOB).doc('groups/g2').delete());
    await assertFails(db(env, BOB).doc('groups/g2').update({ name: 'x' }));
  });
});

describe('groups: chat messages', () => {
  it('member listens to the chat (orderBy createdAt desc, limit)', async () => {
    await assertSucceeds(db(env, DAVE).collection('groups/g1/messages').orderBy('createdAt', 'desc').limit(50).get());
  });
  it('non-member and anonymous cannot read the chat', async () => {
    await assertFails(db(env, ADMIN).collection('groups/g1/messages').get());
    await assertFails(db(env, null).collection('groups/g1/messages').get());
  });
  it('member sends a message as itself only', async () => {
    await assertSucceeds(db(env, DAVE).doc('groups/g1/messages/m2').set(msg(DAVE)));
    await assertFails(db(env, DAVE).doc('groups/g1/messages/m3').set(msg(BOB)));
  });
  it('non-member cannot post in the chat', async () => {
    await assertFails(db(env, ADMIN).doc('groups/g1/messages/m4').set(msg(ADMIN)));
  });
  it('banned member cannot post in the chat', async () => {
    await assertFails(db(env, CARL).doc('groups/g1/messages/m5').set(msg(CARL)));
  });
  it('messages are immutable; sender or admin delete', async () => {
    await assertFails(db(env, DAVE).doc('groups/g1/messages/m1').update({ text: 'edit' }));
    await assertFails(db(env, ALICE).doc('groups/g1/messages/m1').delete());
    await assertSucceeds(db(env, DAVE).doc('groups/g1/messages/m1').delete());
  });
  it('admin deletes any message', async () => {
    await assertSucceeds(db(env, ADMIN).doc('groups/g1/messages/m1').delete());
  });
});

describe('groups: demo seeding', () => {
  it('demo account creates a demo group with demo members (batch) and joins it', async () => {
    const f = db(env, DEMO);
    const b = f.batch();
    b.set(f.doc('groups/demo_group_1'), groupDoc('demo_group_1', { ownerId: 'demo_friend_1', memberIds: ['demo_friend_1'] }));
    b.set(f.doc('groups/demo_group_1/members/demo_friend_1'), memberDoc('OWNER'));
    await assertSucceeds(b.commit());
    const j = f.batch();
    j.update(f.doc('groups/demo_group_1'), { memberIds: FV.arrayUnion(DEMO), memberCount: FV.increment(1), updatedAt: 2 });
    j.set(f.doc(`groups/demo_group_1/members/${DEMO}`), memberDoc('MEMBER'));
    j.update(f.doc(`users/${DEMO}`), { groupIds: FV.arrayUnion('demo_group_1') });
    await assertSucceeds(j.commit());
    await assertSucceeds(f.doc('groups/demo_group_1/messages/demo_msg_1').set(msg('demo_friend_1')));
  });
});
