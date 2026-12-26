#!/usr/bin/env perl
# role-names.pl <file.sql>: one role name per line, for every role the file grants to, revokes from, owns,
# sets, creates, alters, drops or looks up by name (rolname, usename, to_regrole). Comments are ignored.
local $/; my $t = <>; $t =~ s/--[^\n]*//g; $t = lc $t;
my @r;
while ($t =~ /\bgrant\b(.*?)\bto\s+((?:"?[a-z_][a-z0-9_]*"?\s*,\s*)*"?[a-z_][a-z0-9_]*"?)/gs) { push @r, split /\s*,\s*/, $2 }
while ($t =~ /\brevoke\b.*?\bfrom\s+((?:"?[a-z_][a-z0-9_]*"?\s*,\s*)*"?[a-z_][a-z0-9_]*"?)/gs) { push @r, split /\s*,\s*/, $1 }
while ($t =~ /\b(?:owner\s+to|set\s+(?:local\s+)?role|(?:create|alter|drop)\s+role(?:\s+if\s+exists)?|for\s+role|in\s+role)\s+"?([a-z_][a-z0-9_]*)/g) { push @r, $1 }
while ($t =~ /\b(?:rolname|usename)\s*=\s*'([a-z_][a-z0-9_]*)'/g) { push @r, $1 }
while ($t =~ /\bto_regrole\(\s*'([a-z_][a-z0-9_]*)'/g) { push @r, $1 }
s/"//g for @r; print "$_\n" for @r;
