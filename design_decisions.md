# Design Decisions

## Meeting agendas and argumentation

### Use relationship thresholds adjusted by character traits

Division leaders use base mutuality thresholds of 60 for praise and 40 for denouncement, adjusted symmetrically by relative Pathos and Ethos. This gives characters different tendencies to praise or denounce instead of making every leader react identically to the same relationship. The space between the thresholds also leaves room for neither response, rather than forcing every relationship into a positive or negative agenda.

Private talks use a lower base denouncement threshold of 35 and retain an audience-closeness adjustment. A private conversation has a different social context from a division conference; using the division thresholds unchanged would discard that distinction.

### Score arguments about the author in the shared effectivity pipeline

Evidence that would praise an agenda's author can support the agenda, while evidence that would denounce the author can refute it as an ad hominem argument. This allows participants to challenge the credibility of a speaker even when the subject of the evidence is not the agenda itself.

The effect is calculated in `MeetingAgenda`'s canonical effectivity pipeline. Putting it only in an individual NPC routine or planner would risk the UI, other planners, and actual argument execution disagreeing about the same evidence.

## Interception and speaking turns

### Interception must change the active agenda

An interrupter must switch to a different existing agenda or propose a new one. Merely taking over the current speaker's agenda would make interruption a speaker swap without a clear competing objective. Reusing an existing agenda lets participants return to an ally's position; proposing a new one allows them to advance their own.

New proposals use the ordinary `NewAgenda` validation and effects, while the interception is charged only its own action duration. Separate proposal logic could drift in restrictions, costs, or side effects; executing two full actions would charge time twice.

NPCs prefer a valid alternative agenda from themselves or an ally, then consider a valid favored proposal. This makes interception purposeful without requiring a new agenda every time, which could fill a meeting with redundant topics. Private and division meetings share these agenda and interception rules but retain their specialized routines: duplicating the mechanics would invite inconsistent behavior, while making every routine identical would erase meeting-specific roles.

### Protect the interrupter's speaking turn

After an interception, nobody else can intercept until the interrupter's speaking turn ends. The block is meeting-wide, persists across saves, and clears when the speaker changes, including when the speaker leaves. This gives the interrupter an opportunity to speak rather than allowing immediate chains of interruptions. It is not a fixed-time delay or a requirement that every participant speak: either alternative would make the restriction outlast, or end before, the protected turn.

The action's localized invalidity tooltip explains the block. Disabling interception without a reason would make a temporary rule look like a broken control.

### Hand off only to someone present, and avoid waiting as speaker

`EndSpeech` requires the current speaker to nominate another current participant. Allowing an absent or nonexistent character to become speaker can leave a meeting without a participant able to act; allowing self-nomination does not hand over the turn.

When an NPC has no usable routine, a non-speaker can wait, but a speaker hands off to another participant. If alone, the speaker ends the meeting when that is permitted; if neither action is valid, the code reports the impossible state rather than silently returning an invalid wait. Waiting as speaker is not a safe fallback because speakers are not allowed to wait. Handing off is preferred over ending a meeting when another participant remains, since the conversation can continue.

## Division conference opening

The division leader starts the daily conference, but no opening agenda is generated automatically. The leader is expected to propose one using `NewAgenda`. This keeps agenda choice and its normal validation and effects in the leader's routine instead of creating a special, potentially inconsistent agenda at meeting creation. The trade-off is that an opening agenda is not guaranteed if the leader cannot propose one; the meeting does not fabricate a predetermined topic.
