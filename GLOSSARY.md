# GALT

GALT helps freedom-minded people find each other and organise. This glossary fixes the language of its Learn content, the Studio that authors it, and the people who sign in.

## Language

### Content

**Learn content**:
A **Lesson**, **Module** or **Curriculum**: the three kinds of item the **Learn Studio** authors, and the three kinds that can carry **Topics**.
_Avoid_: Content item, resource

**Curriculum**:
An ordered collection of **Modules** that forms a learning path. A **Module** can belong to many **Curricula**.
_Avoid_: Course, track, program

**Module**:
An ordered collection of **Lessons** grouped under one theme. A **Lesson** can belong to many **Modules**.
_Avoid_: Unit, chapter, section

**Lesson**:
A single piece of Learn content: a title, a written body and optional media. It can carry a reward in **OBJ** and is the only kind of content with a **Slug**.
_Avoid_: Article, treatise, lecture, post

**Topic**:
A subject label shared across **Lessons**, **Modules** and **Curricula**. The same **Topic** can appear on any number of items. A **Topic** is written in lower case, and labels that differ only in letter case are the same **Topic**.
_Avoid_: Tag, category, domain, track

**Slug**:
The stable, lowercase, hyphen-separated identifier that names a **Lesson** in its public address. Only **Lessons** have one.
_Avoid_: Path, permalink

**OBJ**:
The unit in which a **Lesson**'s reward is counted. A reward is a whole number of **OBJ**, zero or more.
_Avoid_: Points, credits, tokens

### Publishing state

**Draft**:
Learn content that is not visible to learners and has no time set to become visible.
_Avoid_: Unpublished, hidden

**Scheduled**:
Learn content that is not yet visible to learners and is set to become **Published** at a future date and hour.
_Avoid_: Queued, pending

**Published**:
Learn content that is visible to learners.
_Avoid_: Live, available, released

### Authoring

**Learn Studio**:
The admin-only authoring area for **Lessons**, **Modules** and **Curricula**.
_Avoid_: Learn Admin, admin panel, CMS

### Sign-in

**User**:
A person who has logged in to GALT, recognised through their **Identities**. A **User** comes into being at first login and needs no profile data.
_Avoid_: member, account

**Identity**:
A public key GALT accepts as proof of control of a **User**. A **User** holds at most two: a Lightning **Identity** (an LNURL-auth linking key) and a Nostr **Identity** (a Nostr public key).
_Avoid_: credential, key pair, provider

**Admin**:
A **User** who may open the **Learn Studio**.
_Avoid_: moderator, staff, superuser

**Challenge**:
A random, single-use value GALT issues to a browser, which a wallet or Nostr signer must sign to prove control of an **Identity**. It expires within minutes.
_Avoid_: nonce, token

**Link**:
Attaching a new **Identity** to the signed-in **User**, so that either key logs in to the same **User**.
_Avoid_: add, connect, bind

**Unlink**:
Detaching an **Identity** from a **User**. A **User** always keeps at least one **Identity**.
_Avoid_: remove, disconnect, revoke

**Log in**:
Proving control of an **Identity** to start a session as a **User**. It creates the **User** the first time.
_Avoid_: sign in, authenticate, register
