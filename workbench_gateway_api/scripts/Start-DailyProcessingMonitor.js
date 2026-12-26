// Windows Script Host starts Node with a hidden window and waits for the monitor to exit.
if (WScript.Arguments.length !== 2) WScript.Quit(2);
var node = WScript.Arguments.Item(0);
var monitor = WScript.Arguments.Item(1);
var shell = new ActiveXObject("WScript.Shell");
WScript.Quit(shell.Run('"' + node + '" "' + monitor + '"', 0, true));
