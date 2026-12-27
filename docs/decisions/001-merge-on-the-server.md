# 001: The server merges, from the text each edit began with

Each change to a note's text carries the whole text it began from (`base`), and only the server merges.

**Instead of** naming an earlier version by its number, as the plan first had it. Then the server needs every
version anyone may still be editing, and an app whose answer was lost doesn't know the number of the text it's
typing on: it would have to merge by itself, in the core, exactly as the server does.

**Costs** sending the text twice. Notes are small.

**So** versions are only history, and can be thinned out. The core has no merge code.
