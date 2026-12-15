# GALT

GALT helps freedom-minded people find each other and organise. This glossary fixes the language of its Learn content, the Studio that authors it, the people who sign in, and how they find each other.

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
A single piece of Learn content: a title, a written body and optional media. It can carry a reward in **OBJ** and an optional **Quiz**, and is the only kind of content whose **Slug** forms a public address.
_Avoid_: Article, treatise, lecture, post

**Quiz**:
An optional, single-per-**Lesson** set of 1–5 multiple-choice questions, each with 2–5 answers of which exactly one is correct. A Quiz can be disabled without losing its questions and answers, and re-enabled later.
_Avoid_: Exam, test, assessment

**Topic**:
A subject label shared across **Lessons**, **Modules** and **Curricula**. The same **Topic** can appear on any number of items. A **Topic** is written in lower case, and labels that differ only in letter case are the same **Topic**.
_Avoid_: Tag, category, domain, track

**Slug**:
The stable, lowercase, hyphen-separated identifier carried by each piece of **Learn content**. A **Lesson**'s Slug names it in its public address; **Module** and **Curriculum** Slugs do not yet form public addresses. Slugs are unique within each kind, so a **Module** and a **Curriculum** may share one.
_Avoid_: Path, permalink

**OBJ**:
The unit in which a **Lesson**'s reward is counted. A reward is a whole number of **OBJ**, zero or more.
_Avoid_: Points, credits, tokens

### Learning progress

**Quiz take**:
One pass by a **User** through a **Lesson**'s **Quiz**, answering each question in order. A **User** may start a new take after finishing one; their best score across takes counts toward **Lesson progress**.
_Avoid_: Attempt, run, submission

**Lesson progress**:
A **User**'s completion percentage on a single **Lesson** (0–100%), combining time spent reading the **Lesson** and their best **Quiz take** score. Reaching 100% permanently completes the **Lesson** and awards its **OBJ** reward once.
_Avoid_: Mastery, score, completion rate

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

**Learn package**:
The folder-shaped input for importing **Learn content**: `README.md` at the root plus the files it references. A folder upload, a ZIP archive and a public GitHub folder URL all normalize to a Learn package before validation.
_Avoid_: Import bundle, content archive

**Staged import**:
A checked **Learn package**, its prefilled values and its temporary files held server-side between validation and saving under a single-use token tied to the **Admin**'s session. Nothing in a Staged import is public **Learn content** or a public asset until the prefilled form is saved.
_Avoid_: Pending upload, draft import

**Learn Studio**:
The admin-only authoring area for **Lessons**, **Modules** and **Curricula**.
_Avoid_: Learn Admin, admin panel, CMS

**Topic suggestion**:
A proposal by a **User** for a **Topic** the open library should cover: a title and a short description. It is not **Learn content** until the **Learn Studio** turns it into some.
_Avoid_: proposal, request, idea, feedback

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

### Profile

**Profile**:
What a **User** shows the world: a name, a **Handle**, an avatar, a description and a **Location**. A **User** supplies none of it; GALT starts every **Profile** with a generated name and a **Handle** made from it.
_Avoid_: account, member page, settings

**Handle**:
The name a **User** goes by after `@`, such as `@SpotlessSource`. It runs from 3 to 16 characters, opens with a letter and holds only letters, digits and underscores; it keeps the capitalisation its owner gave it, but two **Handles** that differ only in letter case are the same **Handle**.
_Avoid_: slug, username, nickname

**Connection**:
A link between two **Users** that exists only once each of them has asked to connect with the other. One **User** connecting alone creates only a **Connection request**.
_Avoid_: friend, follower, contact, link

**Connection request**:
A pending ask from one **User** to connect with another who has not yet connected back. It carries a short note from the requester.
_Avoid_: invite, friend request, follow

### Connect

**Location**:
Where a **User**, **Group** or **Event** is. Its precision is whatever its owner chose: an exact point, a city, or only a country.
_Avoid_: place, address, coordinates

**Group**:
A self-governed circle of **Users** that sets its own rules, with no central moderation. A Group may have a location and may hold **Posts** and **Events**.
_Avoid_: circle, community, channel

**Member**:
A **User** who belongs to a **Group**. A **User** is a Member only of a **Group**, never of GALT itself.
_Avoid_: participant, subscriber

**Group join request**:
A pending ask from a signed-in **User** to become a **Member** of a **Group**. A Founder or Admin of the Group approves or declines it.
_Avoid_: application, signup

**Group invitation**:
A pending ask from a **Group**'s Founder or Admin to a **User** to become a **Member** of that Group. It is not a platform **Invitation**, which admits a person to GALT itself.
_Avoid_: invite, invitation (unqualified)

**Soft-deleted Group**:
A **Group** its Founder has retired. It keeps its Members and **Events**, leaves Connect search, and is visible only to its Founder, who can reestablish it; for everyone else GALT answers as if it does not exist.
_Avoid_: deleted Group, archived Group

**Post**:
A message published by a **User** inside a **Group**.
_Avoid_: message, comment, thread

**Event**:
A gathering with a start time and optional end time, hosted by a **Group** or directly by the **User** who created it. A live **Event** may have a **Location**, while an online **Event** carries a join link visible only to logged-in **Users**; it is published immediately unless scheduled for a future time.
_Avoid_: meetup, meeting, salon

**Event format**:
Whether an **Event** happens in person (live) or online. It says nothing about presence: **Online** is only ever a **User**.
_Avoid_: type, mode, kind

**RSVP**:
A **User**'s statement that they are going to an **Event**, together with how many people come with them.
_Avoid_: attendance, registration, ticket

**Hit**:
One result of a Connect search: a **User**, **Group** or **Event**.
_Avoid_: result, match

**Online**:
A **User** who has GALT open in at least one visible browser tab. A **User** who is logged in but has every tab closed or hidden is not Online.
_Avoid_: active, connected, available
