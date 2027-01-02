# Review panel

Five simulated users try the phone app on the emulator, one after the other, and score it. It gives an idea of
how good and useful the app is, without the view of the developer. **They are played by Claude, and don't replace
real beta testers**: use the scores to compare versions and to find problems, not as proof of what people think.

| Reviewer | Looks at |
|---|---|
| `newcomer` | First start, login and playing, without technical knowledge |
| `traveller` | Downloads, outages and watching without a connection |
| `enthusiast` | The player and settings, compared with other Jellyfin apps |
| `undecided` | Finding something to watch, discovery and requests |
| `low-vision` | Large text, labels, contrast and size of the buttons |

All of them score the same six criteria from 1 to 10, or say that they couldn't judge one. The result uses the median of
each: usefulness 25%, ease 20%, reliability 20%, connection 15%, look 10%, accessibility 10%.

Each reviewer starts with a freshly reset app, in an empty folder. They don't get the code, `CLAUDE.md`, the documents
or the answers of the others, and can only run what `try.sh` lets through.

## Run it

```bash
./gradlew assembleLibreDebug
. e2e/device.sh
use_emulator && start_servers && install_app
make_video; server stop=1; start_servers     # once, so that videos can be played
bash e2e/panel/run.sh                        # or only some: run.sh newcomer traveller
```

`claude` has to be installed and logged in, and its usage counts for that account. The result is in
`e2e/.cache/panel/<date>/`: `scorecard.md`, `scores.json`, the full answers and the pictures. Check the problems
before fixing them, because a reviewer can be wrong.

To compare two versions, leave `brief.md`, the reviewers and the weights as they are. To add a reviewer, add a file
to `reviewers`, which starts with `start: fresh` or `start: logged_in`.
