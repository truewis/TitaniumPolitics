# Design Decisions

## Meeting agendas and argumentation

### Integer agenda strength and segmented displays

Agenda strength and information effectivity use signed integers. Pass and rejection thresholds depend on agenda difficulty: praise, denouncement, proof of work and meeting appointments use +3/−1; requests, promises and party praise or denouncement use +4/−2; nominations and budgets use +6/−3; dismissals and policy changes use +8/−4.

The existing confidence-, freshness- and repetition-adjusted evidence score is halved and its magnitude truncated. A zero base is ineffective, even with preparation or attention. Otherwise preparation adds one and meeting attention adds zero to four to the magnitude without changing its sign. Any known, unpresented information may be used. The result is recorded when presented so later changes do not rewrite its displayed effect. Mutuality continues to use the previous continuous evidence and attention calculations rather than the new agenda units; changes to the sequence of actions can still affect overall meeting outcomes.

Agenda strength and evidence effectivity are shown as segmented bars rather than numbers, except when the magnitude or threshold exceeds six. Bars retain a fixed width as segments are added; blue denotes support and red opposition. Agenda outlines indicate the applicable thresholds. Attention has four purple segments and an animated flame at levels three and four. Pre-meeting preparation does not display an estimated effectivity because the eventual agenda and audience are not yet known.

Denouncing a character or party and firing a manager each add one attention; other agenda proposals subtract one. Information follows its agenda's classification, with an additional point for opposing the agenda and another if it rejects the agenda. These changes are combined before clamping attention to zero through four, and evidence effectivity uses the attention at the start of the action.

Saves with active meetings from the former rules are rejected explicitly; legacy saves without active meetings remain readable. New active meetings carry a rules version, the legacy attention used for mutuality, and the presented evidence scores.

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

## Engineering projects and competing requests

In earlier five-day simulations, engineers started projects but staffing often failed to reach or pass a meeting. After adding the bounded wait, evidence forecast, and preparation priority, one run produced four staffing proposals, all unresolved, and 36 unstaffed projects. None of its 61 daily division and workplace conferences passed an agenda. After allowing neutral reports to support requests, relaxing apparatus examination, and favoring supporters for the next speaker, a later five-day run produced four staffing proposals: one passed and was executed, while three remained unresolved. One of 27 active projects had assigned workers at the end, but none had progressed; the staffed project lacked its repair materials in the final snapshot. The staffing decision is therefore possible end to end, but project progress remains unverified in this run.

### Separate engineering setup from workplace labor

An engineer can start repair or construction at a place with a workplace, regardless of membership. Like other actions, setup creates the project immediately and occupies the engineer for two hours; postponing the effect would introduce an inconsistent action lifecycle. The project starts without assigned workers and consumes its materials gradually as labor is performed. This makes staffing and supply meaningful choices instead of granting an instant improvement for an upfront payment.

Material information can support or oppose construction requests based on whether it shows enough for one ideal hour of work. Requiring the entire recipe upfront would contradict gradual supply, while providing no relevant evidence would leave construction requests unable to gather support.

Proposers may present evidence for their own agendas even when their self-mutuality is neutral. Other participants still choose whether to support or oppose according to their relationships; proposing a request does not automatically make it pass.

Workplace leaders raise project staffing at the workplace's daily conference rather than repeatedly pursuing a moving overseer for a private meeting. Overseers prioritize attending that conference over ordinary work, but not emergencies. Scheduled latecomers may still travel to and join a meeting already in progress. This gives staffing a practical route to discussion without removing normal persuasion, disagreement, or the overseer's choice whether to carry out an approved request.

Before opening a workplace conference, its leader waits for missing scheduled reports for up to 30 minutes, bounded by the ordinary meeting-start window. The leader uses a character-specific line to make this delay understandable. Waiting before the meeting avoids spending meeting attention on repeated handoffs and avoids changing the rule that speakers cannot wait. The cap prevents one absent report from holding the conference indefinitely; normal start requirements still apply.

Leaders and interested reports can anticipate staffing proposals and prepare relevant apparatus evidence before the conference. Matching evidence is specific to the apparatus rather than merely the workplace, since unrelated machinery does not establish whether the proposed staffing helps. Preparation strengthens effective evidence but is not required to present it: information must be available or obtainable, and the request can still be rejected or ignored.

Reports who do not dislike their leader anticipate and support the leader's requests, including when their relationship is neutral; reports who dislike the leader continue to look for counterarguments. Policy responses still follow policy preferences. This avoids treating neutrality as an unwillingness to participate, while preserving political opposition. Apparatus examination no longer requires the engineer trait, so an otherwise authorized report can collect evidence; division access and the existing meeting restrictions still apply.

When handing over their own agenda, a leader favors an attending supporter, preferring one with unused prepared supporting evidence. The report's attitude toward the leader, or policy stance for a policy agenda, matters more than the leader's personal opinion of the report. If no supporter is present, the usual handoff remains available rather than trapping the speaker. This improves the opportunity for discussion without guaranteeing that an agenda passes.

Within four hours of a workplace conference, its leader prioritizes collecting and preparing evidence for their own predicted staffing proposal over routine repair and supply, but only when the necessary travel and actions fit within the meeting's start window. Emergency work and attending a meeting still take precedence, and work already underway is not interrupted. Without this temporary priority, maintenance can repeatedly crowd out preparation; giving it permanent priority or overriding attendance would create a different source of neglected work or missed conferences.

Repair replaces the original apparatus during work. Existing storage remains usable, but production and transport pause; the apparatus returns at the next repair tier when work finishes. Construction provides no normal function until completion. Project labor depends on the phosphorus-equivalent value of materials, with a minimum for valueless materials. New repairs require one tenth of the corresponding base man-hours, including the minimum; construction is unchanged. Ideal staffing targets 48 working hours, so smaller projects may finish sooner with the minimum of one worker. Actual elapsed time depends on workers and supplies; existing saved projects retain their recorded requirements.

Workplace leaders pursue maintenance and seek staffing for unfinished projects, while only ambitious leaders or those with Pathos greater than 13 initiate construction. Leaders can request staffing through ordinary meeting decisions, while overseers can also directly adjust their own workplace's planned staffing through SetWorkers. Overseers plan staffing even when project materials are missing, allowing the treasurer's forecast to recognize the resulting demand; actual work still requires materials and available labor. Repair and its staffing take precedence over construction and supply requests so routine resource shortages do not indefinitely crowd out maintenance.

Supply requests address the source workplace's treasurer, who is authorized to perform official transfers, rather than its manager, who would first need to delegate the work. Requests still use ordinary meeting and consent rules, and a cabinet meeting can address a treasurer only when that treasurer is present.

Private trade and supply discussions anticipate official resource-transfer requests as private-meeting agendas, not only as scheduled conference agendas. The private-meeting planner records both the source and destination resource evidence: source stock establishes that the transfer is possible, while destination stock establishes the shortage or need. WorkRoutine combines these private predictions with ordinary conference predictions before collecting evidence or preparing information. The resulting private transfer evidence is prepared with `PrepareInfoRoutine(includePrivateMeetingAgendas=true)`, so `AddInfo` in the actual private meeting can match the same `OfficialResourceTransfer` request the routine created. This keeps evidence forecasting consistent with the meeting lifecycle instead of making official supply requests evidence-free.

Treasurers can also independently deliver supplies after learning their own workplace's stock. They favor reachable workplaces in their own division, then others, and replenish forecast needs up to ten operating hours while retaining ten hours for their own workplace. Forecasts use planned staffing, including stalled equipment and unfinished projects, rather than current production: otherwise shortages can disappear from the forecast precisely when production stops. Deliveries are limited and rechecked against current stock and need; without a source reserve or a cooldown, treasurers could drain their own workplace or repeatedly shuttle tiny quantities. Meetings, explicit requests and urgent maintenance remain higher priority.

Energy is distributed automatically, not carried by characters. Official and unofficial transfers therefore reject energy, and supply routines do not request or schedule it. In addition to matching the distribution model, this avoids treating energy's much larger numerical units as physical cargo and immobilizing treasurers for extreme durations. The existing hourly distribution only balances places containing energy storage; this decision does not change that coverage or undo freezes already recorded in saves.

NPC construction duplicates a type already present at the workplace, with at most two of each type and one active project at a time. This conservative policy gives ambitious leaders a way to expand without repeatedly proposing unrestricted equipment that the workplace may not need; it is not a substitute for assessing actual demand. New manways and elevators are excluded because they require an explicit destination to establish a functioning connection. Existing ones can still be repaired.

### Separate the treasurer's journey from the transport network

An official transfer moves the resources and treasurer to the destination immediately, then freezes the treasurer for the longer of character travel time and logistics overhead. This follows the immediate-effect action model without making deliveries instantaneous in terms of the treasurer's availability. The trade-off is that neither the treasurer nor the cargo is simulated at intermediate locations or in transit.

Proactive deliveries require an access-aware path for the treasurer, including authorization and usable passageways. The resource transport route is calculated separately for each resource using network throughput; it can pass through places the treasurer cannot enter, and may differ from the treasurer's route. This lets infrastructure influence delivery duration without requiring the person to accompany each shipment along its exact route, but it does not represent a single escorted journey. Where no resource route is found, the action falls back to manual carrying at the configured base capacity per hour.

Liquid-pipe base throughput is thirty times its original value for every liquid the pipe can carry, including water and clean water. Official transfers choose the route with the greatest bottleneck throughput, and mixed shipments add amount divided by throughput for each resource. Cargo infrastructure carries solids, pipes carry liquids or their configured gas, and energy is not carried. Unofficial transfers use manual carrying. The travel time remains a lower bound; durations over twelve hours are rejected for both kinds of transfer. NPC shipment routines reduce the amount when capacity is the limiting factor, but cannot overcome a journey that alone takes too long. Existing transfer freezes are not recalculated.

Atmospheric water vapor uses the gas key `steam`, distinct from the liquid resource `water`. Gas absorption and emission use `steam`; ordinary production, consumption and storage retain liquid `water`. Pipe generation can consequently distinguish the two phases. This applies to new games; older saves containing atmospheric `water` or gas pipes filtered to `water` are not migrated or supported.

Every official transfer now requires the source treasurer to have an accessible route to the destination, including transfers initiated by the player or through requests. The action reports an unreachable destination to the UI. The treasurer's path can still differ from the cargo route; accessibility does not require the person to enter every place the cargo passes through.

New games generate resource-specific liquid and gas pipe networks after the corridor graph exists. The generator links eligible producers, consumers and storage across non-adjacent places, including workplace buildings, and joins compatible network components where a route and corridor space permit. A source must have a treasurer in its responsible division who can travel to the destination; current stock is not required when planning infrastructure. Pipes carry stored resources handled by official transfer, not atmospheric gas absorption or emissions. Atmospheric steam therefore does not receive pipes solely because an apparatus emits or absorbs it.

Shared pipe sections are sized for the sum of their assigned consumers' ideal hourly needs, including water wages and distributions. A consumer served by several sources divides its estimated demand between them; storage-only links use an estimate based on source production. The smallest sufficient pipe tier is selected, capped at tier III. Routing accounts for existing corridor infrastructure and tries alternative paths when space is insufficient; an unrouteable connection is logged. Elevator corridors use the existing small-corridor radius fallback for their space budget. Pipes do not move resources automatically, and their presence does not guarantee a particular transfer will select them. Existing saves are not regenerated.

New games also generate a shared solid-cargo network from ideal production, consumption, storage and ration wages, and connect the mine and excavation shaft locations into a cargo backbone where routes have room. Gentle grades use railways; steep or vertical segments use cargo lifts. Manway I connections selected for rail are widened to manway II at both ends, with corridor space accounted for. Generated pipes and cargo equipment run at their rated throughput while intact and not under construction or repair, independently of staffing, power, temperature and congestion. Existing transport apparatus retains its original efficiency behavior. Networks support transfers but do not move resources on their own. Existing saves are not regenerated.

Transfer requests retain individual shipment quantities and their proof information across saves. Delivery can take several trips, and each issuer must learn enough shipment proofs to cover the requested quantities before the request completes. The first shipment must start by a timed request's deadline; subsequent shipments can continue afterwards. An untagged matching shipment is assigned to at most one request.

The network uses graph search rather than requiring adjacent producer and consumer workplaces, and reuses shared segments rather than building a separate pipe for every delivery. Planning from ideal demand keeps temporarily idle or resource-starved consumers visible; using current stock instead would omit infrastructure for future deliveries. The tier-III cap and limited corridor space mean installed capacity can still be lower than estimated demand, and access restrictions can leave a producer or consumer unconnected. The transfer's reachability check prevents the immediate-move action from teleporting a treasurer to an inaccessible destination; it deliberately does not require the cargo and treasurer to use the same path.

### Allow competing commitments as arguments, not objective vetoes

A participant can argue that a requested worker is busy by presenting a known competing request, even if its timing is flexible, unspecified, or non-overlapping. This is a political argument rather than proof that performance is impossible. The existing agenda effectivity pipeline evaluates it, including source trust and repetition, so players and NPCs see the same rationale. Dislike can motivate an NPC to use the argument, but cannot create information they do not know.
