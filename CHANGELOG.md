# Changelog

What changes in each release of Divvyrune. Development builds between releases are numbered after the last
release (`1.0.0.3`); before 1.0.0 they were `0.9.N`. Plans for later releases are in [ROADMAP.md](ROADMAP.md).

## 1.0.0 (unreleased)

First release.

- No more Check: you listen. While a build settles its ways out show nothing; once its loop has come round, every
  marble that leaves is counted (2/7: two of the seven so far left here) for one more loop, and then the shares lock,
  green where they're right. A right lock is the solve: the music resolves, the best is kept and the button becomes
  Stats. Rates in, shares out: inputs keep their rates; outputs and targets are shares of the marbles leaving.
- The level builder saves with its own Save button, once the build locks right.
- A way out's count goes up the moment its marbles cross out, as you hear and see them leave.
- Sound lab: Randomize sets everything but the master volume at random; tunings save under a name on the device to
  load, rename or delete, and Paste reads one in from Copy settings.
- The wood look now sounds like the wireframe (glassy, brighter, roomier), and in the sound lab each look has its own
  sound, tuned on its own; Copy settings sends both.
- Sound lab: belt corners can move a marble's pitch, splitters can move it by their own step or set it outright, and a
  marble's notes can bend with its speed, pile, path, input or its own value. Chords take their own colour while the
  build settles, while it's counted, and once it locks right or wrong.

- Eleven lessons come first (T1–T11): finishing a belt, drawing a long one round blocks, bridging, turning a group,
  then placing, turning and closing splitters and convergers, and one line in or out per side. Each opens on a demo
  to click through (back, next, skip; it comes back every time), where a finger makes the move and a line says how
  the pieces behave; then a puzzle of its own, any build that works. The puzzle's starting pieces are fixed in place.
  The early lessons show no numbers: every output just needs marbles. New players start on T1; a lesson's build
  never becomes a machine.
- Four more lessons (T12–T15) with exact targets: shares (a splitter after a splitter, then thirds), loops (a belt
  back into a converger, then fifths), lining the ways in and out up across the middle so a build can be a machine,
  and placing your own T14 solve as a machine, which only T15's tray offers.
- The game opens on a home page: the logo build running and playing its music, with Tutorial, Play, Create (your levels and the builder)
  and Settings. Each opens its list of levels; a level's back arrow (or Back) returns to its list, and the list's to
  the home page. The level number's sheet keeps Build as text and deleting a custom level.
- Blocks can play a sound: select one to pick its instrument (none by default) and its note; each marble passing beside it
  plays it and the block pulses. The sound is saved with the build and in its code (`K:kick+3`).
- Sound lab: eleven new percussion instruments — kick, 808 boom, tom, taiko, rim, ride, crash, conga, bongo, cajón
  and log drum — and a Follow pitch knob on every sound, from the instrument's own pitch to the note's.
- Blocks: a new piece that belts go round and nothing leaves past. It counts for neither pieces nor area.
- A new default sound and look: a wider, echoing mix with a plucked pad and a bell on the loop, glass notes as
  marbles leave, and marbles that speed up after splitters and slow after convergers, coloured by speed, with trails,
  piles as drops and bursts sized by speed.
- The game is called Divvyrune: you scrawl runes that divvy. It installs as a new app (`com.schwii.divvyrune`), so
  builds from before the rename don't carry over.
- 17 levels, from a quarter to one thirtieth, two of them with two inputs to split apart and recombine.
- Marbles enter and leave on the sides of the build: an input stays where you put it, touching the build's edge, and
  feeds the first piece in its row or column (anywhere else it says why it can't feed); whatever points out of the
  build with a clear line to the edge leaves there. Each side takes one input or one way out, so a build has at most four; what no output needs leaves on a side of its own. Outputs ask
  for shares and the ways out are matched to them.
- An empty board shows a dashed start cell: an input dropped beside it faces into it, ready for the first piece.
- Splitters and convergers can close sides: drag along a join or belt again to undo it, and drag a splitter's side
  out to the edge to open or close it.
- Bridges: draw a belt straight across another and they cross without meeting. A bridge left with one line goes back
  to being a belt; there's no bridge in the tray any more.
- Sound: your build plays itself as it runs. Each level has its own key, and each way out its own chord: the build
  plays one chord per loop, a way out that isn't right yet hangs unresolved, and once every way out is right the
  build resolves. Short loops hold each chord for a few passes, and now and then a round adds one more chord.
  Splitters move marbles through the chord's notes; every marble appearing and every marble leaving sounds; marbles
  meeting in one cell strum a chord, one bell per marble; each piece plays at its own rate, so your fractions become
  the rhythm. How many sounds play at once swells and ebbs with a rune. Whatever makes a sound flashes, and a marble
  that sounds sends out a ring like a drop landing in water. Slow runes turn
  underneath (filter, room, echo, flange, which instruments play), drawn from the build's pieces, numbers and loop, so
  it never plays quite the same way twice. Wood sounds woody, wireframe glassy. Sound can be turned off in Settings.
- A hidden sound lab (tap the version line in Settings seven times) tunes every part of the sound live on the build
  you're playing: harmony and scales, how splitters move pitch, rhythm, tempo, each sound (on or off, instrument,
  level, octave, ring), the room and small-speaker settings, with presets, a phone speaker preview and a way to
  pretend the build is solved. It copies the tuning out to share. Choices are dropdowns and values are knobs (drag
  right or up), several to a row. Every sound can be tuned or silenced, the chord pad, solved bells and loop mark
  included, along with the rune voices, each rune's depth, accents, the room, echo and compressor. New sounds can be
  switched on there: marbles joining or leaving a pile, a pile rolling on, a way out coming right, the loop being
  found; and new percussion: shaker, clap, snare, drum, wood block and cowbell.
- The sound lab has experiments: splitters and convergers that slow marbles down or speed them up by their ratio
  (a 3-way splitter to a third, a 2-input converger to double, multiplying along the path, between limits you set;
  live play only), piles drawn as one drop as wide as the cube root of its marbles (up to a size you set) that warms
  with its size, and new ways to pitch a pile (strummed, up the chord, or one note from its sum, its sum folded into
  an octave, or its size).
- Marbles in a pile heading into a splitter are drawn going the way they'll be dealt, and the splitter's flipper moves
  once per pile instead of flicking between branches.
- More sound lab experiments: fading trails behind the marbles, marble colours, and a switch for the splitter's
  highlight. A marble's colour, its trail's length and a drop's size can each follow its speed, pile size, pitch,
  how far it has come, its input or a value of its own.
- Every piece sounds as a marble crosses its edge: entering and leaving splitters, convergers, bridges and machines,
  leaving an input and leaving the build each have their own sound in the sound lab (the new ones off to start).
  Sounds and flashes come the moment a marble crosses, at any marble speed, not as it sets off from a cell's middle.
- Every sound that's on plays: no cap on sounds a tick, splitters and convergers sound for every marble, and loop
  accents (now off to start) only make beats louder, never silence the rest.
- The sound lab has tabs: Sounds, Harmony, Rhythm, Mix, Runes and Experiments.
- Sounds go out early by the delay your phone reports for its speaker or Bluetooth headphones, so they land as the
  marble crosses; a sound lab knob nudges it for phones that report it wrong.
- Each sound picks what it shows: the piece pulsing, a ripple, a glow, a shockwave, glass shards, paint splatter or
  sparks, flying the way the marble was going and as fast. Ways out shatter into glass to start. The lab sets their
  colour (the sound's, the marble's or white) and what their size follows.
- A marble leaving through a way out lights the whole path it came, in its colour, fading over a second (in the
  sound lab, the way-out sound's "light its path").
- The sound lab's phone speaker preview is gone: the lab plays on the phone itself.
- The sound lab's switch for showing sounds sits with what sounds show, at the top of the Sounds tab.
- When the flange rune swells and the sound starts to warble, the board ripples gently with it, its lines unbroken.
- Runes: lit runes turn as the build plays; tap one to hold it where it is (it dims) and hear what it moves. Held
  runes stay held on that level.
- The speed button runs ×¼, ×½, ×1 (the default, the old ×½) and ×2; the old ×4 and ×16 are gone.
- You hear what you see: every marble's sound plays at the exact moment it crosses, however close together, even
  over Bluetooth; marbles sounding the same note at once each play their own note, from where they are.
- A build needs at least two pieces to pass; levels a single piece could solve are gone.
- Machines: a level's best builds (fewest pieces, smallest area) become machines you can place in other
  levels as a single piece, from the Machines button in the tray. A machine keeps the sides it was built with and
  turns like any piece; every piece inside counts. When its level gets a better build (or an equally good newer one) it shows an amber dot, and
  opening the level moves it to the new build if the sides still match. A level can't be solved with its own machine.
- A machine shows its whole build inside its cell and marbles run through it in view. Only builds whose inputs and
  outputs line up across the middle (left and right on one row, top and bottom in one column) become machines, so
  their lines meet the middle of each side, straight on to the lines around them.
- Belts draw out of a machine's ways out and into its inputs like any other piece, and retrace away the same; a
  belt drawn to the wrong side of a machine says which way that side goes.
- Settings (the gear in the top strip): switch between the wood look and a wireframe look, white lines and dots on
  dark across the whole app, with no arrows, just faint dots where grid lines meet (machines show their own finer grid): lines keep one width on screen at every zoom, and each splitter
  lights only the branch its next marble takes.
- A new icon: the logo build's lines in the wireframe look, joining, crossing, splitting and looping back, its lines
  running off the edges.
- In the wireframe look, a bridge no longer nicks the end of the line running into it from above or the left.
- Blocks fill their cells, so neighbouring pieces meet without gaps.
- The wood look follows the wireframe: wide carved channels and glass marbles that keep their size at every zoom, lit
  softly from the top left; no arrows; machines as one maple slab with their channels carved in. As in the
  wireframe, a splitter dims the branches its next marble won't take; convergers take whatever comes, so none dim.
- Levels solved before machines arrived offer their solutions as machines too.
- Build codes name machines by a hash of their build and carry those builds with them, so a shared code builds
  anywhere and adds its machines to yours.
- Every input rate is in marbles per tick.
- Inputs send 1, a marble every tick, so divisions read plainly (1 in, 1/4 and 3/4 out). Pieces carry as much as
  reaches them, so loops and joined inputs can run over 1 without splitting first. Two streams is now 1 + 1/2 into
  3/4 and 3/4; Swap 2/3 + 1 into 5/6 and 5/6.
- Each way out's tag shows its share of what leaves, red once locked unless it meets an output (or carries exactly the rest).
- Machine cards say what goes in and what comes out (1 → 1/4 · 3/4), and so does tapping a placed machine.
- Walnut and maple blocks: belts, splitters, convergers and bridges, as many as you like; loops allowed.
- Every block's exact share is worked out as a fraction (tap it to see), and the ways out are counted as the build plays.
- Two metrics for every solve, each with its own best: pieces (every cell but the inputs) and footprint (the
  area of the rectangle around the machine, so 3×5 beats 4×4). Improving one can cost the other. Each metric's histogram compares your build with 100 solutions the solver found for the level.
- The step counter counts through the machine's cycle (step 3 of 18) once it settles, instead of growing forever.
- Levels shown as numbered cards: solved ones outlined green with their solution, started ones with the build so far.
  The sheet opens at the level you're on.
- Level builder: set up to three inputs' rates, up to three targets and whether 3-way splits are allowed (or let Surprise me
  pick a target), build a solution, and once it locks right save it to Your levels to play again. A saved level
  opens on its solution, solved, and that solution is a machine for other levels.
- A build behaves the same however its pieces were placed, and the same after the app restarts.
- Live readouts: the input's rate and each output's counted share, with sparklines.
- Marbles never wait: a cell holds as many as reach it, so nothing jams. Marbles that meet travel on together, a
  splitter deals a pile out in turns, and where marbles meet is the build's rhythm: lay the same pieces out
  differently and it plays differently. Pause and Step one tick at a time; tap a piece for the most marbles it has
  held at once.
- Touch controls: tap a piece for its numbers, Rotate and Delete; drag it to move it; drag from it to draw a belt;
  drag the table to pan; pinch to zoom; Select for groups; Undo.
- Builds as short text codes to copy and paste.
- Offline, no permissions, no ads, no tracking.
