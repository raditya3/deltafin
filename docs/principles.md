# Principles for new features

Read this before planning a feature or changing how an existing one works. If a feature can't follow a
principle, say so and ask before building it.

The principles are in order of importance. If two of them conflict, the one with the lower number wins: a
recommendation with large images, for example, must not make a slow connection unusable.

## Who it is for

- People with a budget phone of ₹15,000 to ₹20,000. An expensive one may not hide that something is slow.
- People in remote areas, where the internet is slow or missing, and where the battery may have to last.
- People with little time and attention.
- People who look for something new, but don't know yet what they want to watch.

## The two parts of the app

| Part | Where | What for |
|---|---|---|
| What the user has | Home, library and downloads, from Jellyfin | Continue, play and download |
| Discovery | Its own tab, from Seerr | Find and request something new |

They stay separate tabs, each with its own search. Don't merge them, and don't mix titles that the user
doesn't have into the home screen or the library.

## 1. Works with a poor connection and a small battery

- Decide first what the feature does on a slow connection, without one, and when it is lost halfway.
- Browsing, searching and requesting stay usable at 1 Mbit/s.
- Help the user to prepare for the time without a connection: make it easy to see what is worth downloading
  now, such as the next episodes, and what can be watched offline.
- Show what is already on the device right away, and load the rest afterwards. Never block a whole screen
  because one part of it is slow or has failed.
- Keep what the user does offline, and send it when the server is back.
- Continue after an interruption instead of starting over.
- Load only what is needed: images in the size they are shown, long lists in parts, nothing twice.
- Do work in the background only if the user benefits from it. Bundle it, let Android schedule it, and
  follow the settings for battery, Wi-Fi and mobile data. Don't ask a server again and again.

## 2. Runs well on a budget phone

The reference is a phone that costs ₹15,000 to ₹20,000 in India: 4 GB of memory, 8 cores of which 2 are fast
(such as the Dimensity 6300), an HD+ screen (720 x 1600) and 128 GB of storage.

| What | Limit on the reference |
|---|---|
| Start, with the app closed before | The first screen within 2 seconds |
| Scrolling and animations | At most 5% slow frames, none that takes longer than 0.7 seconds |
| Memory (PSS) while browsing and playing | At most 300 MB, and it doesn't grow with the length of a video or list |

- Keep in memory only what is on the screen or comes next. Decode images when they are shown, in the size they
  are shown.
- Never read files, use the database or decode images on the main thread.
- Use the video and audio decoders of the phone. Decoding in software is slow and uses a lot of battery.
- Texts and buttons fit on the small screen, also with a larger font.
- Measure it on the budget phone emulator before and after a change, because a fast phone hides it.

## 3. Clean screens and few taps

- Every screen has one main action, which is easy to see and reach.
- Something on the home screen plays within 2 taps of opening the app.
- Count the taps from opening the app to the goal. A change must not add taps to playing, downloading or
  requesting a title.
- The home screen starts with the carousel of suggestions. What the user is in the middle of comes directly
  below it, before everything else.
- Choose a good default instead of asking. Ask only when a wrong guess would cost the user something, such
  as mobile data, storage or a deleted download.
- Show only what helps with the next decision, and the details after a tap.
- Add a setting only if no default suits most people.
- Use short, simple texts. An error says what happened and what to do next.

## 4. Discovery recommends what to watch

This is about the discovery tab.

- Assume that the user has no title in mind. The tab starts with recommendations, and search is for those who
  already know.
- Let them choose by mood: genre, rating, length, decade and similar, with a tap instead of typing.
- Base recommendations on what they have watched and requested, and say why a title is recommended if it
  isn't obvious.
- Never end with an empty screen. Offer something else when there are no results.

## 5. Seamless between discovery and what the user has

The tabs are separate, but going from one to the other takes no effort.

- Show on every title in discovery what can be done with it now: play, request, or wait for a request.
- A title that the user has always opens in Jellyfin, also when it was found in discovery.
- Lead from one to the other: from a title they have to similar new ones, and from a search without a result
  in the library to the same search in discovery.
- Be honest about waiting. A request can take days or be refused, so show its state, and tell the user when
  the title can be watched. Check for it together with other work, to save battery.
- Use the same kind of cards and the same words in both.
- Everything else still works when Seerr isn't connected or can't be reached.

## TV

The TV app has no downloads and no discovery, so what is said about them is only for the phone. The rest is
for both, with presses on the remote instead of taps.

## Check before a feature is done

- [ ] Tried on a slow connection, without one, and with one that is lost halfway
- [ ] Within the limits of a budget phone: start, scrolling and memory, and nothing is cut off on the small screen
- [ ] No needless background work or loading
- [ ] The number of taps to the goal is known, and can't be lower without losing something
- [ ] In discovery: someone without a title in mind finds something to watch
- [ ] Discovery and what the user has stay separate, but lead to each other where it helps
- [ ] The feature works without Seerr, unless it is part of discovery
