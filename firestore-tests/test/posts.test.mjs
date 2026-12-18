// posts/{pid} + likes + comments
import { describe, it, before, beforeEach, after } from 'node:test';
import { setupEnv, db, seed, seedUsers, postDoc, assertSucceeds, assertFails, FV, ALICE, BOB, CARL, ADMIN, DEMO } from './helpers.mjs';

let env;
before(async () => { env = await setupEnv(); });
after(async () => { await env.cleanup(); });
beforeEach(async () => {
  await env.clearFirestore();
  await seedUsers(env);
  await seed(env, async (f) => {
    await f.doc('posts/p1').set(postDoc({ authorId: BOB, likeCount: 1, commentCount: 1 }));
    await f.doc(`posts/p1/likes/${CARL}`).set({ uid: CARL, createdAt: 1 });
    await f.doc('posts/p1/comments/c1').set({ authorId: BOB, authorName: 'Bob', text: 'Top', createdAt: 1, updatedAt: 1 });
    await f.doc('posts/hiddenBob').set(postDoc({ authorId: BOB, hidden: true }));
    await f.doc('posts/hiddenAlice').set(postDoc({ authorId: ALICE, hidden: true }));
  });
});

const comment = (authorId) => ({ authorId, authorName: authorId, text: 'Bravo', createdAt: 2, updatedAt: 2 });

describe('posts: read (ForumRepo query shapes)', () => {
  it('member: hidden == false and authorId == me', async () => {
    const f = db(env, ALICE);
    await assertSucceeds(f.collection('posts').where('hidden', '==', false).limit(100).get());
    await assertSucceeds(f.collection('posts').where('authorId', '==', ALICE).limit(100).get());
  });
  it('member: unconstrained / ordered feed is refused', async () => {
    await assertFails(db(env, ALICE).collection('posts').orderBy('createdAt', 'desc').limit(100).get());
  });
  it('admin: orderBy createdAt desc limit (sees hidden posts)', async () => {
    await assertSucceeds(db(env, ADMIN).collection('posts').orderBy('createdAt', 'desc').limit(100).get());
  });
  it('hidden post: author and admin can get it, others cannot', async () => {
    await assertSucceeds(db(env, ALICE).doc('posts/hiddenAlice').get());
    await assertSucceeds(db(env, ADMIN).doc('posts/hiddenBob').get());
    await assertFails(db(env, ALICE).doc('posts/hiddenBob').get());
  });
  it('anonymous cannot read posts, comments or likes', async () => {
    const f = db(env, null);
    await assertFails(f.collection('posts').where('hidden', '==', false).get());
    await assertFails(f.collection('posts/p1/comments').get());
    await assertFails(f.doc(`posts/p1/likes/${CARL}`).get());
  });
  it('member reads comments (orderBy createdAt) and its like doc', async () => {
    await assertSucceeds(db(env, ALICE).collection('posts/p1/comments').orderBy('createdAt', 'asc').get());
    await assertSucceeds(db(env, ALICE).doc(`posts/p1/likes/${ALICE}`).get());
  });
});

describe('posts: create / edit / delete', () => {
  it('member publishes (counters 0, not pinned, not hidden)', async () => {
    await assertSucceeds(db(env, ALICE).doc('posts/n1').set(postDoc()));
  });
  it('forged counters, pinned, hidden or author are refused', async () => {
    const f = db(env, ALICE);
    await assertFails(f.doc('posts/n2').set(postDoc({ likeCount: 5 })));
    await assertFails(f.doc('posts/n2').set(postDoc({ commentCount: 3 })));
    await assertFails(f.doc('posts/n2').set(postDoc({ pinned: true })));
    await assertFails(f.doc('posts/n2').set(postDoc({ hidden: true })));
    await assertFails(f.doc('posts/n2').set(postDoc({ authorId: BOB })));
  });
  it('banned member cannot publish', async () => {
    await assertFails(db(env, CARL).doc('posts/n3').set(postDoc({ authorId: CARL })));
  });
  it('author edits text/media/tags; cannot pin itself; others cannot edit', async () => {
    await assertSucceeds(db(env, BOB).doc('posts/p1').update({ text: 'Edit', mediaUrl: 'https://x/y.jpg', mediaType: 'IMAGE', updatedAt: 2 }));
    await assertFails(db(env, BOB).doc('posts/p1').update({ pinned: true }));
    await assertFails(db(env, ALICE).doc('posts/p1').update({ text: 'Pirate' }));
  });
  it('admin pins / hides; member cannot; admin cannot rewrite text', async () => {
    await assertFails(db(env, ALICE).doc('posts/p1').update({ pinned: true }));
    await assertSucceeds(db(env, ADMIN).doc('posts/p1').update({ pinned: true, updatedAt: 2 }));
    await assertSucceeds(db(env, ADMIN).doc('posts/p1').update({ hidden: true, updatedAt: 3 }));
    await assertFails(db(env, ADMIN).doc('posts/p1').update({ text: 'Censure' }));
  });
  it('delete: author or admin; banned author cannot', async () => {
    await assertFails(db(env, ALICE).doc('posts/p1').delete());
    await assertSucceeds(db(env, ALICE).doc('posts/hiddenAlice').delete());
    await assertSucceeds(db(env, ADMIN).doc('posts/p1').delete());
    await seed(env, (f) => f.doc('posts/byCarl').set(postDoc({ authorId: CARL })));
    await assertFails(db(env, CARL).doc('posts/byCarl').delete());
  });
});

describe('posts: likes (batch like doc + likeCount step)', () => {
  const like = (who, step, likeId = who) => {
    const f = db(env, who);
    const b = f.batch();
    if (step > 0) b.set(f.doc(`posts/p1/likes/${likeId}`), { uid: likeId, createdAt: 2 });
    else b.delete(f.doc(`posts/p1/likes/${likeId}`));
    b.update(f.doc('posts/p1'), { likeCount: FV.increment(step), updatedAt: 2 });
    return b.commit();
  };
  it('like then unlike', async () => {
    await assertSucceeds(like(ALICE, 1));
    await assertSucceeds(like(ALICE, -1));
  });
  it('counter moves by one step at most', async () => {
    await assertFails(like(ALICE, 2));
  });
  it('counter never goes negative', async () => {
    await seed(env, (f) => f.doc('posts/p1').update({ likeCount: 0 }));
    await assertFails(db(env, ALICE).doc('posts/p1').update({ likeCount: FV.increment(-1) }));
  });
  it('cannot like on behalf of someone else', async () => {
    await assertFails(like(ALICE, 1, BOB));
  });
  it('banned member cannot like or unlike', async () => {
    await assertFails(like(CARL, -1));
  });
});

describe('posts: comments (batch comment + commentCount)', () => {
  it('member comments', async () => {
    const f = db(env, ALICE);
    const b = f.batch();
    b.set(f.doc('posts/p1/comments/c2'), comment(ALICE));
    b.update(f.doc('posts/p1'), { commentCount: FV.increment(1), updatedAt: 2 });
    await assertSucceeds(b.commit());
  });
  it('cannot comment as someone else', async () => {
    await assertFails(db(env, ALICE).doc('posts/p1/comments/c3').set(comment(BOB)));
  });
  it('banned member cannot comment', async () => {
    await assertFails(db(env, CARL).doc('posts/p1/comments/c4').set(comment(CARL)));
  });
  it('comments are immutable', async () => {
    await assertFails(db(env, BOB).doc('posts/p1/comments/c1').update({ text: 'x' }));
  });
  it('author deletes its comment with commentCount -1; others cannot', async () => {
    await assertFails(db(env, ALICE).doc('posts/p1/comments/c1').delete());
    const f = db(env, BOB);
    const b = f.batch();
    b.delete(f.doc('posts/p1/comments/c1'));
    b.update(f.doc('posts/p1'), { commentCount: FV.increment(-1), updatedAt: 2 });
    await assertSucceeds(b.commit());
  });
  it('admin deletes any comment', async () => {
    await assertSucceeds(db(env, ADMIN).doc('posts/p1/comments/c1').delete());
  });
});

describe('posts: demo seeding', () => {
  it('demo account seeds a demo_ post with demo_ comments (batch)', async () => {
    const f = db(env, DEMO);
    const b = f.batch();
    b.set(f.doc('posts/demo_post_1'), postDoc({ authorId: 'demo_friend_1', likeCount: 12, commentCount: 1, pinned: true }));
    b.set(f.doc('posts/demo_post_1/comments/demo_comment_1'), comment('demo_friend_2'));
    await assertSucceeds(b.commit());
  });
  it('a normal member cannot seed demo_ posts', async () => {
    await assertFails(db(env, ALICE).doc('posts/demo_post_9').set(postDoc({ authorId: 'demo_friend_1' })));
  });
});
