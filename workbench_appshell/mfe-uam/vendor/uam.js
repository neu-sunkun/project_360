//#region \0rolldown/runtime.js
var e = (e, t) => () => (t || (e((t = { exports: {} }).exports, t), e = null), t.exports), t = /* @__PURE__ */ e(((e) => {
	var t = Symbol.for("react.element"), n = Symbol.for("react.portal"), r = Symbol.for("react.fragment"), i = Symbol.for("react.strict_mode"), a = Symbol.for("react.profiler"), o = Symbol.for("react.provider"), s = Symbol.for("react.context"), c = Symbol.for("react.forward_ref"), l = Symbol.for("react.suspense"), u = Symbol.for("react.memo"), d = Symbol.for("react.lazy"), f = Symbol.iterator;
	function p(e) {
		return typeof e != "object" || !e ? null : (e = f && e[f] || e["@@iterator"], typeof e == "function" ? e : null);
	}
	var m = {
		isMounted: function() {
			return !1;
		},
		enqueueForceUpdate: function() {},
		enqueueReplaceState: function() {},
		enqueueSetState: function() {}
	}, h = Object.assign, g = {};
	function _(e, t, n) {
		this.props = e, this.context = t, this.refs = g, this.updater = n || m;
	}
	_.prototype.isReactComponent = {}, _.prototype.setState = function(e, t) {
		if (typeof e != "object" && typeof e != "function" && e != null) throw Error("setState(...): takes an object of state variables to update or a function which returns an object of state variables.");
		this.updater.enqueueSetState(this, e, t, "setState");
	}, _.prototype.forceUpdate = function(e) {
		this.updater.enqueueForceUpdate(this, e, "forceUpdate");
	};
	function v() {}
	v.prototype = _.prototype;
	function y(e, t, n) {
		this.props = e, this.context = t, this.refs = g, this.updater = n || m;
	}
	var b = y.prototype = new v();
	b.constructor = y, h(b, _.prototype), b.isPureReactComponent = !0;
	var x = Array.isArray, S = Object.prototype.hasOwnProperty, C = { current: null }, w = {
		key: !0,
		ref: !0,
		__self: !0,
		__source: !0
	};
	function T(e, n, r) {
		var i, a = {}, o = null, s = null;
		if (n != null) for (i in n.ref !== void 0 && (s = n.ref), n.key !== void 0 && (o = "" + n.key), n) S.call(n, i) && !w.hasOwnProperty(i) && (a[i] = n[i]);
		var c = arguments.length - 2;
		if (c === 1) a.children = r;
		else if (1 < c) {
			for (var l = Array(c), u = 0; u < c; u++) l[u] = arguments[u + 2];
			a.children = l;
		}
		if (e && e.defaultProps) for (i in c = e.defaultProps, c) a[i] === void 0 && (a[i] = c[i]);
		return {
			$$typeof: t,
			type: e,
			key: o,
			ref: s,
			props: a,
			_owner: C.current
		};
	}
	function E(e, n) {
		return {
			$$typeof: t,
			type: e.type,
			key: n,
			ref: e.ref,
			props: e.props,
			_owner: e._owner
		};
	}
	function D(e) {
		return typeof e == "object" && !!e && e.$$typeof === t;
	}
	function O(e) {
		var t = {
			"=": "=0",
			":": "=2"
		};
		return "$" + e.replace(/[=:]/g, function(e) {
			return t[e];
		});
	}
	var k = /\/+/g;
	function A(e, t) {
		return typeof e == "object" && e && e.key != null ? O("" + e.key) : t.toString(36);
	}
	function ee(e, r, i, a, o) {
		var s = typeof e;
		(s === "undefined" || s === "boolean") && (e = null);
		var c = !1;
		if (e === null) c = !0;
		else switch (s) {
			case "string":
			case "number":
				c = !0;
				break;
			case "object": switch (e.$$typeof) {
				case t:
				case n: c = !0;
			}
		}
		if (c) return c = e, o = o(c), e = a === "" ? "." + A(c, 0) : a, x(o) ? (i = "", e != null && (i = e.replace(k, "$&/") + "/"), ee(o, r, i, "", function(e) {
			return e;
		})) : o != null && (D(o) && (o = E(o, i + (!o.key || c && c.key === o.key ? "" : ("" + o.key).replace(k, "$&/") + "/") + e)), r.push(o)), 1;
		if (c = 0, a = a === "" ? "." : a + ":", x(e)) for (var l = 0; l < e.length; l++) {
			s = e[l];
			var u = a + A(s, l);
			c += ee(s, r, i, u, o);
		}
		else if (u = p(e), typeof u == "function") for (e = u.call(e), l = 0; !(s = e.next()).done;) s = s.value, u = a + A(s, l++), c += ee(s, r, i, u, o);
		else if (s === "object") throw r = String(e), Error("Objects are not valid as a React child (found: " + (r === "[object Object]" ? "object with keys {" + Object.keys(e).join(", ") + "}" : r) + "). If you meant to render a collection of children, use an array instead.");
		return c;
	}
	function j(e, t, n) {
		if (e == null) return e;
		var r = [], i = 0;
		return ee(e, r, "", "", function(e) {
			return t.call(n, e, i++);
		}), r;
	}
	function te(e) {
		if (e._status === -1) {
			var t = e._result;
			t = t(), t.then(function(t) {
				(e._status === 0 || e._status === -1) && (e._status = 1, e._result = t);
			}, function(t) {
				(e._status === 0 || e._status === -1) && (e._status = 2, e._result = t);
			}), e._status === -1 && (e._status = 0, e._result = t);
		}
		if (e._status === 1) return e._result.default;
		throw e._result;
	}
	var M = { current: null }, N = { transition: null }, ne = {
		ReactCurrentDispatcher: M,
		ReactCurrentBatchConfig: N,
		ReactCurrentOwner: C
	};
	function re() {
		throw Error("act(...) is not supported in production builds of React.");
	}
	e.Children = {
		map: j,
		forEach: function(e, t, n) {
			j(e, function() {
				t.apply(this, arguments);
			}, n);
		},
		count: function(e) {
			var t = 0;
			return j(e, function() {
				t++;
			}), t;
		},
		toArray: function(e) {
			return j(e, function(e) {
				return e;
			}) || [];
		},
		only: function(e) {
			if (!D(e)) throw Error("React.Children.only expected to receive a single React element child.");
			return e;
		}
	}, e.Component = _, e.Fragment = r, e.Profiler = a, e.PureComponent = y, e.StrictMode = i, e.Suspense = l, e.__SECRET_INTERNALS_DO_NOT_USE_OR_YOU_WILL_BE_FIRED = ne, e.act = re, e.cloneElement = function(e, n, r) {
		if (e == null) throw Error("React.cloneElement(...): The argument must be a React element, but you passed " + e + ".");
		var i = h({}, e.props), a = e.key, o = e.ref, s = e._owner;
		if (n != null) {
			if (n.ref !== void 0 && (o = n.ref, s = C.current), n.key !== void 0 && (a = "" + n.key), e.type && e.type.defaultProps) var c = e.type.defaultProps;
			for (l in n) S.call(n, l) && !w.hasOwnProperty(l) && (i[l] = n[l] === void 0 && c !== void 0 ? c[l] : n[l]);
		}
		var l = arguments.length - 2;
		if (l === 1) i.children = r;
		else if (1 < l) {
			c = Array(l);
			for (var u = 0; u < l; u++) c[u] = arguments[u + 2];
			i.children = c;
		}
		return {
			$$typeof: t,
			type: e.type,
			key: a,
			ref: o,
			props: i,
			_owner: s
		};
	}, e.createContext = function(e) {
		return e = {
			$$typeof: s,
			_currentValue: e,
			_currentValue2: e,
			_threadCount: 0,
			Provider: null,
			Consumer: null,
			_defaultValue: null,
			_globalName: null
		}, e.Provider = {
			$$typeof: o,
			_context: e
		}, e.Consumer = e;
	}, e.createElement = T, e.createFactory = function(e) {
		var t = T.bind(null, e);
		return t.type = e, t;
	}, e.createRef = function() {
		return { current: null };
	}, e.forwardRef = function(e) {
		return {
			$$typeof: c,
			render: e
		};
	}, e.isValidElement = D, e.lazy = function(e) {
		return {
			$$typeof: d,
			_payload: {
				_status: -1,
				_result: e
			},
			_init: te
		};
	}, e.memo = function(e, t) {
		return {
			$$typeof: u,
			type: e,
			compare: t === void 0 ? null : t
		};
	}, e.startTransition = function(e) {
		var t = N.transition;
		N.transition = {};
		try {
			e();
		} finally {
			N.transition = t;
		}
	}, e.unstable_act = re, e.useCallback = function(e, t) {
		return M.current.useCallback(e, t);
	}, e.useContext = function(e) {
		return M.current.useContext(e);
	}, e.useDebugValue = function() {}, e.useDeferredValue = function(e) {
		return M.current.useDeferredValue(e);
	}, e.useEffect = function(e, t) {
		return M.current.useEffect(e, t);
	}, e.useId = function() {
		return M.current.useId();
	}, e.useImperativeHandle = function(e, t, n) {
		return M.current.useImperativeHandle(e, t, n);
	}, e.useInsertionEffect = function(e, t) {
		return M.current.useInsertionEffect(e, t);
	}, e.useLayoutEffect = function(e, t) {
		return M.current.useLayoutEffect(e, t);
	}, e.useMemo = function(e, t) {
		return M.current.useMemo(e, t);
	}, e.useReducer = function(e, t, n) {
		return M.current.useReducer(e, t, n);
	}, e.useRef = function(e) {
		return M.current.useRef(e);
	}, e.useState = function(e) {
		return M.current.useState(e);
	}, e.useSyncExternalStore = function(e, t, n) {
		return M.current.useSyncExternalStore(e, t, n);
	}, e.useTransition = function() {
		return M.current.useTransition();
	}, e.version = "18.3.1";
})), n = /* @__PURE__ */ e(((e, n) => {
	n.exports = t();
})), r = /* @__PURE__ */ e(((e) => {
	function t(e, t) {
		var n = e.length;
		e.push(t);
		a: for (; 0 < n;) {
			var r = n - 1 >>> 1, a = e[r];
			if (0 < i(a, t)) e[r] = t, e[n] = a, n = r;
			else break a;
		}
	}
	function n(e) {
		return e.length === 0 ? null : e[0];
	}
	function r(e) {
		if (e.length === 0) return null;
		var t = e[0], n = e.pop();
		if (n !== t) {
			e[0] = n;
			a: for (var r = 0, a = e.length, o = a >>> 1; r < o;) {
				var s = 2 * (r + 1) - 1, c = e[s], l = s + 1, u = e[l];
				if (0 > i(c, n)) l < a && 0 > i(u, c) ? (e[r] = u, e[l] = n, r = l) : (e[r] = c, e[s] = n, r = s);
				else if (l < a && 0 > i(u, n)) e[r] = u, e[l] = n, r = l;
				else break a;
			}
		}
		return t;
	}
	function i(e, t) {
		var n = e.sortIndex - t.sortIndex;
		return n === 0 ? e.id - t.id : n;
	}
	if (typeof performance == "object" && typeof performance.now == "function") {
		var a = performance;
		e.unstable_now = function() {
			return a.now();
		};
	} else {
		var o = Date, s = o.now();
		e.unstable_now = function() {
			return o.now() - s;
		};
	}
	var c = [], l = [], u = 1, d = null, f = 3, p = !1, m = !1, h = !1, g = typeof setTimeout == "function" ? setTimeout : null, _ = typeof clearTimeout == "function" ? clearTimeout : null, v = typeof setImmediate < "u" ? setImmediate : null;
	typeof navigator < "u" && navigator.scheduling !== void 0 && navigator.scheduling.isInputPending !== void 0 && navigator.scheduling.isInputPending.bind(navigator.scheduling);
	function y(e) {
		for (var i = n(l); i !== null;) {
			if (i.callback === null) r(l);
			else if (i.startTime <= e) r(l), i.sortIndex = i.expirationTime, t(c, i);
			else break;
			i = n(l);
		}
	}
	function b(e) {
		if (h = !1, y(e), !m) {
			if (n(c) !== null) m = !0, j(x);
			else {
				var t = n(l);
				t !== null && te(b, t.startTime - e);
			}
		}
	}
	function x(t, i) {
		m = !1, h && (h = !1, _(w), w = -1), p = !0;
		var a = f;
		try {
			for (y(i), d = n(c); d !== null && (!(d.expirationTime > i) || t && !D());) {
				var o = d.callback;
				if (typeof o == "function") {
					d.callback = null, f = d.priorityLevel;
					var s = o(d.expirationTime <= i);
					i = e.unstable_now(), typeof s == "function" ? d.callback = s : d === n(c) && r(c), y(i);
				} else r(c);
				d = n(c);
			}
			if (d !== null) var u = !0;
			else {
				var g = n(l);
				g !== null && te(b, g.startTime - i), u = !1;
			}
			return u;
		} finally {
			d = null, f = a, p = !1;
		}
	}
	var S = !1, C = null, w = -1, T = 5, E = -1;
	function D() {
		return !(e.unstable_now() - E < T);
	}
	function O() {
		if (C !== null) {
			var t = e.unstable_now();
			E = t;
			var n = !0;
			try {
				n = C(!0, t);
			} finally {
				n ? k() : (S = !1, C = null);
			}
		} else S = !1;
	}
	var k;
	if (typeof v == "function") k = function() {
		v(O);
	};
	else if (typeof MessageChannel < "u") {
		var A = new MessageChannel(), ee = A.port2;
		A.port1.onmessage = O, k = function() {
			ee.postMessage(null);
		};
	} else k = function() {
		g(O, 0);
	};
	function j(e) {
		C = e, S || (S = !0, k());
	}
	function te(t, n) {
		w = g(function() {
			t(e.unstable_now());
		}, n);
	}
	e.unstable_IdlePriority = 5, e.unstable_ImmediatePriority = 1, e.unstable_LowPriority = 4, e.unstable_NormalPriority = 3, e.unstable_Profiling = null, e.unstable_UserBlockingPriority = 2, e.unstable_cancelCallback = function(e) {
		e.callback = null;
	}, e.unstable_continueExecution = function() {
		m || p || (m = !0, j(x));
	}, e.unstable_forceFrameRate = function(e) {
		0 > e || 125 < e ? console.error("forceFrameRate takes a positive int between 0 and 125, forcing frame rates higher than 125 fps is not supported") : T = 0 < e ? Math.floor(1e3 / e) : 5;
	}, e.unstable_getCurrentPriorityLevel = function() {
		return f;
	}, e.unstable_getFirstCallbackNode = function() {
		return n(c);
	}, e.unstable_next = function(e) {
		switch (f) {
			case 1:
			case 2:
			case 3:
				var t = 3;
				break;
			default: t = f;
		}
		var n = f;
		f = t;
		try {
			return e();
		} finally {
			f = n;
		}
	}, e.unstable_pauseExecution = function() {}, e.unstable_requestPaint = function() {}, e.unstable_runWithPriority = function(e, t) {
		switch (e) {
			case 1:
			case 2:
			case 3:
			case 4:
			case 5: break;
			default: e = 3;
		}
		var n = f;
		f = e;
		try {
			return t();
		} finally {
			f = n;
		}
	}, e.unstable_scheduleCallback = function(r, i, a) {
		var o = e.unstable_now();
		switch (typeof a == "object" && a ? (a = a.delay, a = typeof a == "number" && 0 < a ? o + a : o) : a = o, r) {
			case 1:
				var s = -1;
				break;
			case 2:
				s = 250;
				break;
			case 5:
				s = 1073741823;
				break;
			case 4:
				s = 1e4;
				break;
			default: s = 5e3;
		}
		return s = a + s, r = {
			id: u++,
			callback: i,
			priorityLevel: r,
			startTime: a,
			expirationTime: s,
			sortIndex: -1
		}, a > o ? (r.sortIndex = a, t(l, r), n(c) === null && r === n(l) && (h ? (_(w), w = -1) : h = !0, te(b, a - o))) : (r.sortIndex = s, t(c, r), m || p || (m = !0, j(x))), r;
	}, e.unstable_shouldYield = D, e.unstable_wrapCallback = function(e) {
		var t = f;
		return function() {
			var n = f;
			f = t;
			try {
				return e.apply(this, arguments);
			} finally {
				f = n;
			}
		};
	};
})), i = /* @__PURE__ */ e(((e, t) => {
	t.exports = r();
})), a = /* @__PURE__ */ e(((e) => {
	var t = n(), r = i();
	function a(e) {
		for (var t = "https://reactjs.org/docs/error-decoder.html?invariant=" + e, n = 1; n < arguments.length; n++) t += "&args[]=" + encodeURIComponent(arguments[n]);
		return "Minified React error #" + e + "; visit " + t + " for the full message or use the non-minified dev environment for full errors and additional helpful warnings.";
	}
	var o = /* @__PURE__ */ new Set(), s = {};
	function c(e, t) {
		l(e, t), l(e + "Capture", t);
	}
	function l(e, t) {
		for (s[e] = t, e = 0; e < t.length; e++) o.add(t[e]);
	}
	var u = !(typeof window > "u" || window.document === void 0 || window.document.createElement === void 0), d = Object.prototype.hasOwnProperty, f = /^[:A-Z_a-z\u00C0-\u00D6\u00D8-\u00F6\u00F8-\u02FF\u0370-\u037D\u037F-\u1FFF\u200C-\u200D\u2070-\u218F\u2C00-\u2FEF\u3001-\uD7FF\uF900-\uFDCF\uFDF0-\uFFFD][:A-Z_a-z\u00C0-\u00D6\u00D8-\u00F6\u00F8-\u02FF\u0370-\u037D\u037F-\u1FFF\u200C-\u200D\u2070-\u218F\u2C00-\u2FEF\u3001-\uD7FF\uF900-\uFDCF\uFDF0-\uFFFD\-.0-9\u00B7\u0300-\u036F\u203F-\u2040]*$/, p = {}, m = {};
	function h(e) {
		return d.call(m, e) ? !0 : d.call(p, e) ? !1 : f.test(e) ? m[e] = !0 : (p[e] = !0, !1);
	}
	function g(e, t, n, r) {
		if (n !== null && n.type === 0) return !1;
		switch (typeof t) {
			case "function":
			case "symbol": return !0;
			case "boolean": return r ? !1 : n === null ? (e = e.toLowerCase().slice(0, 5), e !== "data-" && e !== "aria-") : !n.acceptsBooleans;
			default: return !1;
		}
	}
	function _(e, t, n, r) {
		if (t == null || g(e, t, n, r)) return !0;
		if (r) return !1;
		if (n !== null) switch (n.type) {
			case 3: return !t;
			case 4: return !1 === t;
			case 5: return isNaN(t);
			case 6: return isNaN(t) || 1 > t;
		}
		return !1;
	}
	function v(e, t, n, r, i, a, o) {
		this.acceptsBooleans = t === 2 || t === 3 || t === 4, this.attributeName = r, this.attributeNamespace = i, this.mustUseProperty = n, this.propertyName = e, this.type = t, this.sanitizeURL = a, this.removeEmptyString = o;
	}
	var y = {};
	"children dangerouslySetInnerHTML defaultValue defaultChecked innerHTML suppressContentEditableWarning suppressHydrationWarning style".split(" ").forEach(function(e) {
		y[e] = new v(e, 0, !1, e, null, !1, !1);
	}), [
		["acceptCharset", "accept-charset"],
		["className", "class"],
		["htmlFor", "for"],
		["httpEquiv", "http-equiv"]
	].forEach(function(e) {
		var t = e[0];
		y[t] = new v(t, 1, !1, e[1], null, !1, !1);
	}), [
		"contentEditable",
		"draggable",
		"spellCheck",
		"value"
	].forEach(function(e) {
		y[e] = new v(e, 2, !1, e.toLowerCase(), null, !1, !1);
	}), [
		"autoReverse",
		"externalResourcesRequired",
		"focusable",
		"preserveAlpha"
	].forEach(function(e) {
		y[e] = new v(e, 2, !1, e, null, !1, !1);
	}), "allowFullScreen async autoFocus autoPlay controls default defer disabled disablePictureInPicture disableRemotePlayback formNoValidate hidden loop noModule noValidate open playsInline readOnly required reversed scoped seamless itemScope".split(" ").forEach(function(e) {
		y[e] = new v(e, 3, !1, e.toLowerCase(), null, !1, !1);
	}), [
		"checked",
		"multiple",
		"muted",
		"selected"
	].forEach(function(e) {
		y[e] = new v(e, 3, !0, e, null, !1, !1);
	}), ["capture", "download"].forEach(function(e) {
		y[e] = new v(e, 4, !1, e, null, !1, !1);
	}), [
		"cols",
		"rows",
		"size",
		"span"
	].forEach(function(e) {
		y[e] = new v(e, 6, !1, e, null, !1, !1);
	}), ["rowSpan", "start"].forEach(function(e) {
		y[e] = new v(e, 5, !1, e.toLowerCase(), null, !1, !1);
	});
	var b = /[\-:]([a-z])/g;
	function x(e) {
		return e[1].toUpperCase();
	}
	"accent-height alignment-baseline arabic-form baseline-shift cap-height clip-path clip-rule color-interpolation color-interpolation-filters color-profile color-rendering dominant-baseline enable-background fill-opacity fill-rule flood-color flood-opacity font-family font-size font-size-adjust font-stretch font-style font-variant font-weight glyph-name glyph-orientation-horizontal glyph-orientation-vertical horiz-adv-x horiz-origin-x image-rendering letter-spacing lighting-color marker-end marker-mid marker-start overline-position overline-thickness paint-order panose-1 pointer-events rendering-intent shape-rendering stop-color stop-opacity strikethrough-position strikethrough-thickness stroke-dasharray stroke-dashoffset stroke-linecap stroke-linejoin stroke-miterlimit stroke-opacity stroke-width text-anchor text-decoration text-rendering underline-position underline-thickness unicode-bidi unicode-range units-per-em v-alphabetic v-hanging v-ideographic v-mathematical vector-effect vert-adv-y vert-origin-x vert-origin-y word-spacing writing-mode xmlns:xlink x-height".split(" ").forEach(function(e) {
		var t = e.replace(b, x);
		y[t] = new v(t, 1, !1, e, null, !1, !1);
	}), "xlink:actuate xlink:arcrole xlink:role xlink:show xlink:title xlink:type".split(" ").forEach(function(e) {
		var t = e.replace(b, x);
		y[t] = new v(t, 1, !1, e, "http://www.w3.org/1999/xlink", !1, !1);
	}), [
		"xml:base",
		"xml:lang",
		"xml:space"
	].forEach(function(e) {
		var t = e.replace(b, x);
		y[t] = new v(t, 1, !1, e, "http://www.w3.org/XML/1998/namespace", !1, !1);
	}), ["tabIndex", "crossOrigin"].forEach(function(e) {
		y[e] = new v(e, 1, !1, e.toLowerCase(), null, !1, !1);
	}), y.xlinkHref = new v("xlinkHref", 1, !1, "xlink:href", "http://www.w3.org/1999/xlink", !0, !1), [
		"src",
		"href",
		"action",
		"formAction"
	].forEach(function(e) {
		y[e] = new v(e, 1, !1, e.toLowerCase(), null, !0, !0);
	});
	function S(e, t, n, r) {
		var i = y.hasOwnProperty(t) ? y[t] : null;
		(i === null ? r || !(2 < t.length) || t[0] !== "o" && t[0] !== "O" || t[1] !== "n" && t[1] !== "N" : i.type !== 0) && (_(t, n, i, r) && (n = null), r || i === null ? h(t) && (n === null ? e.removeAttribute(t) : e.setAttribute(t, "" + n)) : i.mustUseProperty ? e[i.propertyName] = n === null ? i.type !== 3 && "" : n : (t = i.attributeName, r = i.attributeNamespace, n === null ? e.removeAttribute(t) : (i = i.type, n = i === 3 || i === 4 && !0 === n ? "" : "" + n, r ? e.setAttributeNS(r, t, n) : e.setAttribute(t, n))));
	}
	var C = t.__SECRET_INTERNALS_DO_NOT_USE_OR_YOU_WILL_BE_FIRED, w = Symbol.for("react.element"), T = Symbol.for("react.portal"), E = Symbol.for("react.fragment"), D = Symbol.for("react.strict_mode"), O = Symbol.for("react.profiler"), k = Symbol.for("react.provider"), A = Symbol.for("react.context"), ee = Symbol.for("react.forward_ref"), j = Symbol.for("react.suspense"), te = Symbol.for("react.suspense_list"), M = Symbol.for("react.memo"), N = Symbol.for("react.lazy"), ne = Symbol.for("react.offscreen"), re = Symbol.iterator;
	function ie(e) {
		return typeof e != "object" || !e ? null : (e = re && e[re] || e["@@iterator"], typeof e == "function" ? e : null);
	}
	var P = Object.assign, ae;
	function oe(e) {
		if (ae === void 0) try {
			throw Error();
		} catch (e) {
			var t = e.stack.trim().match(/\n( *(at )?)/);
			ae = t && t[1] || "";
		}
		return "\n" + ae + e;
	}
	var se = !1;
	function ce(e, t) {
		if (!e || se) return "";
		se = !0;
		var n = Error.prepareStackTrace;
		Error.prepareStackTrace = void 0;
		try {
			if (t) {
				if (t = function() {
					throw Error();
				}, Object.defineProperty(t.prototype, "props", { set: function() {
					throw Error();
				} }), typeof Reflect == "object" && Reflect.construct) {
					try {
						Reflect.construct(t, []);
					} catch (e) {
						var r = e;
					}
					Reflect.construct(e, [], t);
				} else {
					try {
						t.call();
					} catch (e) {
						r = e;
					}
					e.call(t.prototype);
				}
			} else {
				try {
					throw Error();
				} catch (e) {
					r = e;
				}
				e();
			}
		} catch (t) {
			if (t && r && typeof t.stack == "string") {
				for (var i = t.stack.split("\n"), a = r.stack.split("\n"), o = i.length - 1, s = a.length - 1; 1 <= o && 0 <= s && i[o] !== a[s];) s--;
				for (; 1 <= o && 0 <= s; o--, s--) if (i[o] !== a[s]) {
					if (o !== 1 || s !== 1) do
						if (o--, s--, 0 > s || i[o] !== a[s]) {
							var c = "\n" + i[o].replace(" at new ", " at ");
							return e.displayName && c.includes("<anonymous>") && (c = c.replace("<anonymous>", e.displayName)), c;
						}
					while (1 <= o && 0 <= s);
					break;
				}
			}
		} finally {
			se = !1, Error.prepareStackTrace = n;
		}
		return (e = e ? e.displayName || e.name : "") ? oe(e) : "";
	}
	function le(e) {
		switch (e.tag) {
			case 5: return oe(e.type);
			case 16: return oe("Lazy");
			case 13: return oe("Suspense");
			case 19: return oe("SuspenseList");
			case 0:
			case 2:
			case 15: return e = ce(e.type, !1), e;
			case 11: return e = ce(e.type.render, !1), e;
			case 1: return e = ce(e.type, !0), e;
			default: return "";
		}
	}
	function ue(e) {
		if (e == null) return null;
		if (typeof e == "function") return e.displayName || e.name || null;
		if (typeof e == "string") return e;
		switch (e) {
			case E: return "Fragment";
			case T: return "Portal";
			case O: return "Profiler";
			case D: return "StrictMode";
			case j: return "Suspense";
			case te: return "SuspenseList";
		}
		if (typeof e == "object") switch (e.$$typeof) {
			case A: return (e.displayName || "Context") + ".Consumer";
			case k: return (e._context.displayName || "Context") + ".Provider";
			case ee:
				var t = e.render;
				return e = e.displayName, e ||= (e = t.displayName || t.name || "", e === "" ? "ForwardRef" : "ForwardRef(" + e + ")"), e;
			case M: return t = e.displayName || null, t === null ? ue(e.type) || "Memo" : t;
			case N:
				t = e._payload, e = e._init;
				try {
					return ue(e(t));
				} catch {}
		}
		return null;
	}
	function de(e) {
		var t = e.type;
		switch (e.tag) {
			case 24: return "Cache";
			case 9: return (t.displayName || "Context") + ".Consumer";
			case 10: return (t._context.displayName || "Context") + ".Provider";
			case 18: return "DehydratedFragment";
			case 11: return e = t.render, e = e.displayName || e.name || "", t.displayName || (e === "" ? "ForwardRef" : "ForwardRef(" + e + ")");
			case 7: return "Fragment";
			case 5: return t;
			case 4: return "Portal";
			case 3: return "Root";
			case 6: return "Text";
			case 16: return ue(t);
			case 8: return t === D ? "StrictMode" : "Mode";
			case 22: return "Offscreen";
			case 12: return "Profiler";
			case 21: return "Scope";
			case 13: return "Suspense";
			case 19: return "SuspenseList";
			case 25: return "TracingMarker";
			case 1:
			case 0:
			case 17:
			case 2:
			case 14:
			case 15:
				if (typeof t == "function") return t.displayName || t.name || null;
				if (typeof t == "string") return t;
		}
		return null;
	}
	function fe(e) {
		switch (typeof e) {
			case "boolean":
			case "number":
			case "string":
			case "undefined": return e;
			case "object": return e;
			default: return "";
		}
	}
	function pe(e) {
		var t = e.type;
		return (e = e.nodeName) && e.toLowerCase() === "input" && (t === "checkbox" || t === "radio");
	}
	function F(e) {
		var t = pe(e) ? "checked" : "value", n = Object.getOwnPropertyDescriptor(e.constructor.prototype, t), r = "" + e[t];
		if (!e.hasOwnProperty(t) && n !== void 0 && typeof n.get == "function" && typeof n.set == "function") {
			var i = n.get, a = n.set;
			return Object.defineProperty(e, t, {
				configurable: !0,
				get: function() {
					return i.call(this);
				},
				set: function(e) {
					r = "" + e, a.call(this, e);
				}
			}), Object.defineProperty(e, t, { enumerable: n.enumerable }), {
				getValue: function() {
					return r;
				},
				setValue: function(e) {
					r = "" + e;
				},
				stopTracking: function() {
					e._valueTracker = null, delete e[t];
				}
			};
		}
	}
	function I(e) {
		e._valueTracker ||= F(e);
	}
	function me(e) {
		if (!e) return !1;
		var t = e._valueTracker;
		if (!t) return !0;
		var n = t.getValue(), r = "";
		return e && (r = pe(e) ? e.checked ? "true" : "false" : e.value), e = r, e !== n && (t.setValue(e), !0);
	}
	function L(e) {
		if (e ||= typeof document < "u" ? document : void 0, e === void 0) return null;
		try {
			return e.activeElement || e.body;
		} catch {
			return e.body;
		}
	}
	function he(e, t) {
		var n = t.checked;
		return P({}, t, {
			defaultChecked: void 0,
			defaultValue: void 0,
			value: void 0,
			checked: n ?? e._wrapperState.initialChecked
		});
	}
	function ge(e, t) {
		var n = t.defaultValue == null ? "" : t.defaultValue, r = t.checked == null ? t.defaultChecked : t.checked;
		n = fe(t.value == null ? n : t.value), e._wrapperState = {
			initialChecked: r,
			initialValue: n,
			controlled: t.type === "checkbox" || t.type === "radio" ? t.checked != null : t.value != null
		};
	}
	function _e(e, t) {
		t = t.checked, t != null && S(e, "checked", t, !1);
	}
	function ve(e, t) {
		_e(e, t);
		var n = fe(t.value), r = t.type;
		if (n != null) r === "number" ? (n === 0 && e.value === "" || e.value != n) && (e.value = "" + n) : e.value !== "" + n && (e.value = "" + n);
		else if (r === "submit" || r === "reset") {
			e.removeAttribute("value");
			return;
		}
		t.hasOwnProperty("value") ? be(e, t.type, n) : t.hasOwnProperty("defaultValue") && be(e, t.type, fe(t.defaultValue)), t.checked == null && t.defaultChecked != null && (e.defaultChecked = !!t.defaultChecked);
	}
	function ye(e, t, n) {
		if (t.hasOwnProperty("value") || t.hasOwnProperty("defaultValue")) {
			var r = t.type;
			if (!(r !== "submit" && r !== "reset" || t.value !== void 0 && t.value !== null)) return;
			t = "" + e._wrapperState.initialValue, n || t === e.value || (e.value = t), e.defaultValue = t;
		}
		n = e.name, n !== "" && (e.name = ""), e.defaultChecked = !!e._wrapperState.initialChecked, n !== "" && (e.name = n);
	}
	function be(e, t, n) {
		(t !== "number" || L(e.ownerDocument) !== e) && (n == null ? e.defaultValue = "" + e._wrapperState.initialValue : e.defaultValue !== "" + n && (e.defaultValue = "" + n));
	}
	var xe = Array.isArray;
	function Se(e, t, n, r) {
		if (e = e.options, t) {
			t = {};
			for (var i = 0; i < n.length; i++) t["$" + n[i]] = !0;
			for (n = 0; n < e.length; n++) i = t.hasOwnProperty("$" + e[n].value), e[n].selected !== i && (e[n].selected = i), i && r && (e[n].defaultSelected = !0);
		} else {
			for (n = "" + fe(n), t = null, i = 0; i < e.length; i++) {
				if (e[i].value === n) {
					e[i].selected = !0, r && (e[i].defaultSelected = !0);
					return;
				}
				t !== null || e[i].disabled || (t = e[i]);
			}
			t !== null && (t.selected = !0);
		}
	}
	function Ce(e, t) {
		if (t.dangerouslySetInnerHTML != null) throw Error(a(91));
		return P({}, t, {
			value: void 0,
			defaultValue: void 0,
			children: "" + e._wrapperState.initialValue
		});
	}
	function we(e, t) {
		var n = t.value;
		if (n == null) {
			if (n = t.children, t = t.defaultValue, n != null) {
				if (t != null) throw Error(a(92));
				if (xe(n)) {
					if (1 < n.length) throw Error(a(93));
					n = n[0];
				}
				t = n;
			}
			t ??= "", n = t;
		}
		e._wrapperState = { initialValue: fe(n) };
	}
	function Te(e, t) {
		var n = fe(t.value), r = fe(t.defaultValue);
		n != null && (n = "" + n, n !== e.value && (e.value = n), t.defaultValue == null && e.defaultValue !== n && (e.defaultValue = n)), r != null && (e.defaultValue = "" + r);
	}
	function Ee(e) {
		var t = e.textContent;
		t === e._wrapperState.initialValue && t !== "" && t !== null && (e.value = t);
	}
	function De(e) {
		switch (e) {
			case "svg": return "http://www.w3.org/2000/svg";
			case "math": return "http://www.w3.org/1998/Math/MathML";
			default: return "http://www.w3.org/1999/xhtml";
		}
	}
	function Oe(e, t) {
		return e == null || e === "http://www.w3.org/1999/xhtml" ? De(t) : e === "http://www.w3.org/2000/svg" && t === "foreignObject" ? "http://www.w3.org/1999/xhtml" : e;
	}
	var ke, Ae = function(e) {
		return typeof MSApp < "u" && MSApp.execUnsafeLocalFunction ? function(t, n, r, i) {
			MSApp.execUnsafeLocalFunction(function() {
				return e(t, n, r, i);
			});
		} : e;
	}(function(e, t) {
		if (e.namespaceURI !== "http://www.w3.org/2000/svg" || "innerHTML" in e) e.innerHTML = t;
		else {
			for (ke ||= document.createElement("div"), ke.innerHTML = "<svg>" + t.valueOf().toString() + "</svg>", t = ke.firstChild; e.firstChild;) e.removeChild(e.firstChild);
			for (; t.firstChild;) e.appendChild(t.firstChild);
		}
	});
	function je(e, t) {
		if (t) {
			var n = e.firstChild;
			if (n && n === e.lastChild && n.nodeType === 3) {
				n.nodeValue = t;
				return;
			}
		}
		e.textContent = t;
	}
	var Me = {
		animationIterationCount: !0,
		aspectRatio: !0,
		borderImageOutset: !0,
		borderImageSlice: !0,
		borderImageWidth: !0,
		boxFlex: !0,
		boxFlexGroup: !0,
		boxOrdinalGroup: !0,
		columnCount: !0,
		columns: !0,
		flex: !0,
		flexGrow: !0,
		flexPositive: !0,
		flexShrink: !0,
		flexNegative: !0,
		flexOrder: !0,
		gridArea: !0,
		gridRow: !0,
		gridRowEnd: !0,
		gridRowSpan: !0,
		gridRowStart: !0,
		gridColumn: !0,
		gridColumnEnd: !0,
		gridColumnSpan: !0,
		gridColumnStart: !0,
		fontWeight: !0,
		lineClamp: !0,
		lineHeight: !0,
		opacity: !0,
		order: !0,
		orphans: !0,
		tabSize: !0,
		widows: !0,
		zIndex: !0,
		zoom: !0,
		fillOpacity: !0,
		floodOpacity: !0,
		stopOpacity: !0,
		strokeDasharray: !0,
		strokeDashoffset: !0,
		strokeMiterlimit: !0,
		strokeOpacity: !0,
		strokeWidth: !0
	}, Ne = [
		"Webkit",
		"ms",
		"Moz",
		"O"
	];
	Object.keys(Me).forEach(function(e) {
		Ne.forEach(function(t) {
			t = t + e.charAt(0).toUpperCase() + e.substring(1), Me[t] = Me[e];
		});
	});
	function Pe(e, t, n) {
		return t == null || typeof t == "boolean" || t === "" ? "" : n || typeof t != "number" || t === 0 || Me.hasOwnProperty(e) && Me[e] ? ("" + t).trim() : t + "px";
	}
	function Fe(e, t) {
		for (var n in e = e.style, t) if (t.hasOwnProperty(n)) {
			var r = n.indexOf("--") === 0, i = Pe(n, t[n], r);
			n === "float" && (n = "cssFloat"), r ? e.setProperty(n, i) : e[n] = i;
		}
	}
	var Ie = P({ menuitem: !0 }, {
		area: !0,
		base: !0,
		br: !0,
		col: !0,
		embed: !0,
		hr: !0,
		img: !0,
		input: !0,
		keygen: !0,
		link: !0,
		meta: !0,
		param: !0,
		source: !0,
		track: !0,
		wbr: !0
	});
	function Le(e, t) {
		if (t) {
			if (Ie[e] && (t.children != null || t.dangerouslySetInnerHTML != null)) throw Error(a(137, e));
			if (t.dangerouslySetInnerHTML != null) {
				if (t.children != null) throw Error(a(60));
				if (typeof t.dangerouslySetInnerHTML != "object" || !("__html" in t.dangerouslySetInnerHTML)) throw Error(a(61));
			}
			if (t.style != null && typeof t.style != "object") throw Error(a(62));
		}
	}
	function Re(e, t) {
		if (e.indexOf("-") === -1) return typeof t.is == "string";
		switch (e) {
			case "annotation-xml":
			case "color-profile":
			case "font-face":
			case "font-face-src":
			case "font-face-uri":
			case "font-face-format":
			case "font-face-name":
			case "missing-glyph": return !1;
			default: return !0;
		}
	}
	var ze = null;
	function Be(e) {
		return e = e.target || e.srcElement || window, e.correspondingUseElement && (e = e.correspondingUseElement), e.nodeType === 3 ? e.parentNode : e;
	}
	var Ve = null, He = null, Ue = null;
	function We(e) {
		if (e = Li(e)) {
			if (typeof Ve != "function") throw Error(a(280));
			var t = e.stateNode;
			t && (t = zi(t), Ve(e.stateNode, e.type, t));
		}
	}
	function Ge(e) {
		He ? Ue ? Ue.push(e) : Ue = [e] : He = e;
	}
	function Ke() {
		if (He) {
			var e = He, t = Ue;
			if (Ue = He = null, We(e), t) for (e = 0; e < t.length; e++) We(t[e]);
		}
	}
	function qe(e, t) {
		return e(t);
	}
	function Je() {}
	var Ye = !1;
	function Xe(e, t, n) {
		if (Ye) return e(t, n);
		Ye = !0;
		try {
			return qe(e, t, n);
		} finally {
			Ye = !1, (He !== null || Ue !== null) && (Je(), Ke());
		}
	}
	function Ze(e, t) {
		var n = e.stateNode;
		if (n === null) return null;
		var r = zi(n);
		if (r === null) return null;
		n = r[t];
		a: switch (t) {
			case "onClick":
			case "onClickCapture":
			case "onDoubleClick":
			case "onDoubleClickCapture":
			case "onMouseDown":
			case "onMouseDownCapture":
			case "onMouseMove":
			case "onMouseMoveCapture":
			case "onMouseUp":
			case "onMouseUpCapture":
			case "onMouseEnter":
				(r = !r.disabled) || (e = e.type, r = e !== "button" && e !== "input" && e !== "select" && e !== "textarea"), e = !r;
				break a;
			default: e = !1;
		}
		if (e) return null;
		if (n && typeof n != "function") throw Error(a(231, t, typeof n));
		return n;
	}
	var Qe = !1;
	if (u) try {
		var $e = {};
		Object.defineProperty($e, "passive", { get: function() {
			Qe = !0;
		} }), window.addEventListener("test", $e, $e), window.removeEventListener("test", $e, $e);
	} catch {
		Qe = !1;
	}
	function et(e, t, n, r, i, a, o, s, c) {
		var l = Array.prototype.slice.call(arguments, 3);
		try {
			t.apply(n, l);
		} catch (e) {
			this.onError(e);
		}
	}
	var tt = !1, nt = null, rt = !1, it = null, at = { onError: function(e) {
		tt = !0, nt = e;
	} };
	function ot(e, t, n, r, i, a, o, s, c) {
		tt = !1, nt = null, et.apply(at, arguments);
	}
	function st(e, t, n, r, i, o, s, c, l) {
		if (ot.apply(this, arguments), tt) {
			if (tt) {
				var u = nt;
				tt = !1, nt = null;
			} else throw Error(a(198));
			rt || (rt = !0, it = u);
		}
	}
	function R(e) {
		var t = e, n = e;
		if (e.alternate) for (; t.return;) t = t.return;
		else {
			e = t;
			do
				t = e, t.flags & 4098 && (n = t.return), e = t.return;
			while (e);
		}
		return t.tag === 3 ? n : null;
	}
	function ct(e) {
		if (e.tag === 13) {
			var t = e.memoizedState;
			if (t === null && (e = e.alternate, e !== null && (t = e.memoizedState)), t !== null) return t.dehydrated;
		}
		return null;
	}
	function lt(e) {
		if (R(e) !== e) throw Error(a(188));
	}
	function ut(e) {
		var t = e.alternate;
		if (!t) {
			if (t = R(e), t === null) throw Error(a(188));
			return t === e ? e : null;
		}
		for (var n = e, r = t;;) {
			var i = n.return;
			if (i === null) break;
			var o = i.alternate;
			if (o === null) {
				if (r = i.return, r !== null) {
					n = r;
					continue;
				}
				break;
			}
			if (i.child === o.child) {
				for (o = i.child; o;) {
					if (o === n) return lt(i), e;
					if (o === r) return lt(i), t;
					o = o.sibling;
				}
				throw Error(a(188));
			}
			if (n.return !== r.return) n = i, r = o;
			else {
				for (var s = !1, c = i.child; c;) {
					if (c === n) {
						s = !0, n = i, r = o;
						break;
					}
					if (c === r) {
						s = !0, r = i, n = o;
						break;
					}
					c = c.sibling;
				}
				if (!s) {
					for (c = o.child; c;) {
						if (c === n) {
							s = !0, n = o, r = i;
							break;
						}
						if (c === r) {
							s = !0, r = o, n = i;
							break;
						}
						c = c.sibling;
					}
					if (!s) throw Error(a(189));
				}
			}
			if (n.alternate !== r) throw Error(a(190));
		}
		if (n.tag !== 3) throw Error(a(188));
		return n.stateNode.current === n ? e : t;
	}
	function dt(e) {
		return e = ut(e), e === null ? null : ft(e);
	}
	function ft(e) {
		if (e.tag === 5 || e.tag === 6) return e;
		for (e = e.child; e !== null;) {
			var t = ft(e);
			if (t !== null) return t;
			e = e.sibling;
		}
		return null;
	}
	var pt = r.unstable_scheduleCallback, mt = r.unstable_cancelCallback, ht = r.unstable_shouldYield, gt = r.unstable_requestPaint, _t = r.unstable_now, vt = r.unstable_getCurrentPriorityLevel, yt = r.unstable_ImmediatePriority, bt = r.unstable_UserBlockingPriority, xt = r.unstable_NormalPriority, St = r.unstable_LowPriority, Ct = r.unstable_IdlePriority, wt = null, Tt = null;
	function Et(e) {
		if (Tt && typeof Tt.onCommitFiberRoot == "function") try {
			Tt.onCommitFiberRoot(wt, e, void 0, (e.current.flags & 128) == 128);
		} catch {}
	}
	var Dt = Math.clz32 ? Math.clz32 : At, Ot = Math.log, kt = Math.LN2;
	function At(e) {
		return e >>>= 0, e === 0 ? 32 : 31 - (Ot(e) / kt | 0) | 0;
	}
	var jt = 64, Mt = 4194304;
	function Nt(e) {
		switch (e & -e) {
			case 1: return 1;
			case 2: return 2;
			case 4: return 4;
			case 8: return 8;
			case 16: return 16;
			case 32: return 32;
			case 64:
			case 128:
			case 256:
			case 512:
			case 1024:
			case 2048:
			case 4096:
			case 8192:
			case 16384:
			case 32768:
			case 65536:
			case 131072:
			case 262144:
			case 524288:
			case 1048576:
			case 2097152: return e & 4194240;
			case 4194304:
			case 8388608:
			case 16777216:
			case 33554432:
			case 67108864: return e & 130023424;
			case 134217728: return 134217728;
			case 268435456: return 268435456;
			case 536870912: return 536870912;
			case 1073741824: return 1073741824;
			default: return e;
		}
	}
	function Pt(e, t) {
		var n = e.pendingLanes;
		if (n === 0) return 0;
		var r = 0, i = e.suspendedLanes, a = e.pingedLanes, o = n & 268435455;
		if (o !== 0) {
			var s = o & ~i;
			s === 0 ? (a &= o, a !== 0 && (r = Nt(a))) : r = Nt(s);
		} else o = n & ~i, o === 0 ? a !== 0 && (r = Nt(a)) : r = Nt(o);
		if (r === 0) return 0;
		if (t !== 0 && t !== r && (t & i) === 0 && (i = r & -r, a = t & -t, i >= a || i === 16 && a & 4194240)) return t;
		if (r & 4 && (r |= n & 16), t = e.entangledLanes, t !== 0) for (e = e.entanglements, t &= r; 0 < t;) n = 31 - Dt(t), i = 1 << n, r |= e[n], t &= ~i;
		return r;
	}
	function Ft(e, t) {
		switch (e) {
			case 1:
			case 2:
			case 4: return t + 250;
			case 8:
			case 16:
			case 32:
			case 64:
			case 128:
			case 256:
			case 512:
			case 1024:
			case 2048:
			case 4096:
			case 8192:
			case 16384:
			case 32768:
			case 65536:
			case 131072:
			case 262144:
			case 524288:
			case 1048576:
			case 2097152: return t + 5e3;
			case 4194304:
			case 8388608:
			case 16777216:
			case 33554432:
			case 67108864: return -1;
			case 134217728:
			case 268435456:
			case 536870912:
			case 1073741824: return -1;
			default: return -1;
		}
	}
	function It(e, t) {
		for (var n = e.suspendedLanes, r = e.pingedLanes, i = e.expirationTimes, a = e.pendingLanes; 0 < a;) {
			var o = 31 - Dt(a), s = 1 << o, c = i[o];
			c === -1 ? ((s & n) === 0 || (s & r) !== 0) && (i[o] = Ft(s, t)) : c <= t && (e.expiredLanes |= s), a &= ~s;
		}
	}
	function Lt(e) {
		return e = e.pendingLanes & -1073741825, e === 0 ? e & 1073741824 ? 1073741824 : 0 : e;
	}
	function Rt() {
		var e = jt;
		return jt <<= 1, !(jt & 4194240) && (jt = 64), e;
	}
	function zt(e) {
		for (var t = [], n = 0; 31 > n; n++) t.push(e);
		return t;
	}
	function Bt(e, t, n) {
		e.pendingLanes |= t, t !== 536870912 && (e.suspendedLanes = 0, e.pingedLanes = 0), e = e.eventTimes, t = 31 - Dt(t), e[t] = n;
	}
	function Vt(e, t) {
		var n = e.pendingLanes & ~t;
		e.pendingLanes = t, e.suspendedLanes = 0, e.pingedLanes = 0, e.expiredLanes &= t, e.mutableReadLanes &= t, e.entangledLanes &= t, t = e.entanglements;
		var r = e.eventTimes;
		for (e = e.expirationTimes; 0 < n;) {
			var i = 31 - Dt(n), a = 1 << i;
			t[i] = 0, r[i] = -1, e[i] = -1, n &= ~a;
		}
	}
	function Ht(e, t) {
		var n = e.entangledLanes |= t;
		for (e = e.entanglements; n;) {
			var r = 31 - Dt(n), i = 1 << r;
			i & t | e[r] & t && (e[r] |= t), n &= ~i;
		}
	}
	var z = 0;
	function Ut(e) {
		return e &= -e, 1 < e ? 4 < e ? e & 268435455 ? 16 : 536870912 : 4 : 1;
	}
	var Wt, Gt, Kt, qt, B, Jt = !1, Yt = [], Xt = null, Zt = null, V = null, Qt = /* @__PURE__ */ new Map(), $t = /* @__PURE__ */ new Map(), en = [], tn = "mousedown mouseup touchcancel touchend touchstart auxclick dblclick pointercancel pointerdown pointerup dragend dragstart drop compositionend compositionstart keydown keypress keyup input textInput copy cut paste click change contextmenu reset submit".split(" ");
	function nn(e, t) {
		switch (e) {
			case "focusin":
			case "focusout":
				Xt = null;
				break;
			case "dragenter":
			case "dragleave":
				Zt = null;
				break;
			case "mouseover":
			case "mouseout":
				V = null;
				break;
			case "pointerover":
			case "pointerout":
				Qt.delete(t.pointerId);
				break;
			case "gotpointercapture":
			case "lostpointercapture": $t.delete(t.pointerId);
		}
	}
	function H(e, t, n, r, i, a) {
		return e === null || e.nativeEvent !== a ? (e = {
			blockedOn: t,
			domEventName: n,
			eventSystemFlags: r,
			nativeEvent: a,
			targetContainers: [i]
		}, t !== null && (t = Li(t), t !== null && Gt(t)), e) : (e.eventSystemFlags |= r, t = e.targetContainers, i !== null && t.indexOf(i) === -1 && t.push(i), e);
	}
	function rn(e, t, n, r, i) {
		switch (t) {
			case "focusin": return Xt = H(Xt, e, t, n, r, i), !0;
			case "dragenter": return Zt = H(Zt, e, t, n, r, i), !0;
			case "mouseover": return V = H(V, e, t, n, r, i), !0;
			case "pointerover":
				var a = i.pointerId;
				return Qt.set(a, H(Qt.get(a) || null, e, t, n, r, i)), !0;
			case "gotpointercapture": return a = i.pointerId, $t.set(a, H($t.get(a) || null, e, t, n, r, i)), !0;
		}
		return !1;
	}
	function an(e) {
		var t = Ii(e.target);
		if (t !== null) {
			var n = R(t);
			if (n !== null) {
				if (t = n.tag, t === 13) {
					if (t = ct(n), t !== null) {
						e.blockedOn = t, B(e.priority, function() {
							Kt(n);
						});
						return;
					}
				} else if (t === 3 && n.stateNode.current.memoizedState.isDehydrated) {
					e.blockedOn = n.tag === 3 ? n.stateNode.containerInfo : null;
					return;
				}
			}
		}
		e.blockedOn = null;
	}
	function on(e) {
		if (e.blockedOn !== null) return !1;
		for (var t = e.targetContainers; 0 < t.length;) {
			var n = _n(e.domEventName, e.eventSystemFlags, t[0], e.nativeEvent);
			if (n === null) {
				n = e.nativeEvent;
				var r = new n.constructor(n.type, n);
				ze = r, n.target.dispatchEvent(r), ze = null;
			} else return t = Li(n), t !== null && Gt(t), e.blockedOn = n, !1;
			t.shift();
		}
		return !0;
	}
	function sn(e, t, n) {
		on(e) && n.delete(t);
	}
	function cn() {
		Jt = !1, Xt !== null && on(Xt) && (Xt = null), Zt !== null && on(Zt) && (Zt = null), V !== null && on(V) && (V = null), Qt.forEach(sn), $t.forEach(sn);
	}
	function ln(e, t) {
		e.blockedOn === t && (e.blockedOn = null, Jt || (Jt = !0, r.unstable_scheduleCallback(r.unstable_NormalPriority, cn)));
	}
	function un(e) {
		function t(t) {
			return ln(t, e);
		}
		if (0 < Yt.length) {
			ln(Yt[0], e);
			for (var n = 1; n < Yt.length; n++) {
				var r = Yt[n];
				r.blockedOn === e && (r.blockedOn = null);
			}
		}
		for (Xt !== null && ln(Xt, e), Zt !== null && ln(Zt, e), V !== null && ln(V, e), Qt.forEach(t), $t.forEach(t), n = 0; n < en.length; n++) r = en[n], r.blockedOn === e && (r.blockedOn = null);
		for (; 0 < en.length && (n = en[0], n.blockedOn === null);) an(n), n.blockedOn === null && en.shift();
	}
	var dn = C.ReactCurrentBatchConfig, fn = !0;
	function pn(e, t, n, r) {
		var i = z, a = dn.transition;
		dn.transition = null;
		try {
			z = 1, hn(e, t, n, r);
		} finally {
			z = i, dn.transition = a;
		}
	}
	function mn(e, t, n, r) {
		var i = z, a = dn.transition;
		dn.transition = null;
		try {
			z = 4, hn(e, t, n, r);
		} finally {
			z = i, dn.transition = a;
		}
	}
	function hn(e, t, n, r) {
		if (fn) {
			var i = _n(e, t, n, r);
			if (i === null) li(e, t, r, gn, n), nn(e, r);
			else if (rn(i, e, t, n, r)) r.stopPropagation();
			else if (nn(e, r), t & 4 && -1 < tn.indexOf(e)) {
				for (; i !== null;) {
					var a = Li(i);
					if (a !== null && Wt(a), a = _n(e, t, n, r), a === null && li(e, t, r, gn, n), a === i) break;
					i = a;
				}
				i !== null && r.stopPropagation();
			} else li(e, t, r, null, n);
		}
	}
	var gn = null;
	function _n(e, t, n, r) {
		if (gn = null, e = Be(r), e = Ii(e), e !== null) {
			if (t = R(e), t === null) e = null;
			else if (n = t.tag, n === 13) {
				if (e = ct(t), e !== null) return e;
				e = null;
			} else if (n === 3) {
				if (t.stateNode.current.memoizedState.isDehydrated) return t.tag === 3 ? t.stateNode.containerInfo : null;
				e = null;
			} else t !== e && (e = null);
		}
		return gn = e, null;
	}
	function vn(e) {
		switch (e) {
			case "cancel":
			case "click":
			case "close":
			case "contextmenu":
			case "copy":
			case "cut":
			case "auxclick":
			case "dblclick":
			case "dragend":
			case "dragstart":
			case "drop":
			case "focusin":
			case "focusout":
			case "input":
			case "invalid":
			case "keydown":
			case "keypress":
			case "keyup":
			case "mousedown":
			case "mouseup":
			case "paste":
			case "pause":
			case "play":
			case "pointercancel":
			case "pointerdown":
			case "pointerup":
			case "ratechange":
			case "reset":
			case "resize":
			case "seeked":
			case "submit":
			case "touchcancel":
			case "touchend":
			case "touchstart":
			case "volumechange":
			case "change":
			case "selectionchange":
			case "textInput":
			case "compositionstart":
			case "compositionend":
			case "compositionupdate":
			case "beforeblur":
			case "afterblur":
			case "beforeinput":
			case "blur":
			case "fullscreenchange":
			case "focus":
			case "hashchange":
			case "popstate":
			case "select":
			case "selectstart": return 1;
			case "drag":
			case "dragenter":
			case "dragexit":
			case "dragleave":
			case "dragover":
			case "mousemove":
			case "mouseout":
			case "mouseover":
			case "pointermove":
			case "pointerout":
			case "pointerover":
			case "scroll":
			case "toggle":
			case "touchmove":
			case "wheel":
			case "mouseenter":
			case "mouseleave":
			case "pointerenter":
			case "pointerleave": return 4;
			case "message": switch (vt()) {
				case yt: return 1;
				case bt: return 4;
				case xt:
				case St: return 16;
				case Ct: return 536870912;
				default: return 16;
			}
			default: return 16;
		}
	}
	var yn = null, bn = null, xn = null;
	function Sn() {
		if (xn) return xn;
		var e, t = bn, n = t.length, r, i = "value" in yn ? yn.value : yn.textContent, a = i.length;
		for (e = 0; e < n && t[e] === i[e]; e++);
		var o = n - e;
		for (r = 1; r <= o && t[n - r] === i[a - r]; r++);
		return xn = i.slice(e, 1 < r ? 1 - r : void 0);
	}
	function Cn(e) {
		var t = e.keyCode;
		return "charCode" in e ? (e = e.charCode, e === 0 && t === 13 && (e = 13)) : e = t, e === 10 && (e = 13), 32 <= e || e === 13 ? e : 0;
	}
	function wn() {
		return !0;
	}
	function Tn() {
		return !1;
	}
	function En(e) {
		function t(t, n, r, i, a) {
			for (var o in this._reactName = t, this._targetInst = r, this.type = n, this.nativeEvent = i, this.target = a, this.currentTarget = null, e) e.hasOwnProperty(o) && (t = e[o], this[o] = t ? t(i) : i[o]);
			return this.isDefaultPrevented = (i.defaultPrevented == null ? !1 === i.returnValue : i.defaultPrevented) ? wn : Tn, this.isPropagationStopped = Tn, this;
		}
		return P(t.prototype, {
			preventDefault: function() {
				this.defaultPrevented = !0;
				var e = this.nativeEvent;
				e && (e.preventDefault ? e.preventDefault() : typeof e.returnValue != "unknown" && (e.returnValue = !1), this.isDefaultPrevented = wn);
			},
			stopPropagation: function() {
				var e = this.nativeEvent;
				e && (e.stopPropagation ? e.stopPropagation() : typeof e.cancelBubble != "unknown" && (e.cancelBubble = !0), this.isPropagationStopped = wn);
			},
			persist: function() {},
			isPersistent: wn
		}), t;
	}
	var Dn = {
		eventPhase: 0,
		bubbles: 0,
		cancelable: 0,
		timeStamp: function(e) {
			return e.timeStamp || Date.now();
		},
		defaultPrevented: 0,
		isTrusted: 0
	}, On = En(Dn), kn = P({}, Dn, {
		view: 0,
		detail: 0
	}), An = En(kn), jn, Mn, Nn, Pn = P({}, kn, {
		screenX: 0,
		screenY: 0,
		clientX: 0,
		clientY: 0,
		pageX: 0,
		pageY: 0,
		ctrlKey: 0,
		shiftKey: 0,
		altKey: 0,
		metaKey: 0,
		getModifierState: Gn,
		button: 0,
		buttons: 0,
		relatedTarget: function(e) {
			return e.relatedTarget === void 0 ? e.fromElement === e.srcElement ? e.toElement : e.fromElement : e.relatedTarget;
		},
		movementX: function(e) {
			return "movementX" in e ? e.movementX : (e !== Nn && (Nn && e.type === "mousemove" ? (jn = e.screenX - Nn.screenX, Mn = e.screenY - Nn.screenY) : Mn = jn = 0, Nn = e), jn);
		},
		movementY: function(e) {
			return "movementY" in e ? e.movementY : Mn;
		}
	}), Fn = En(Pn), In = En(P({}, Pn, { dataTransfer: 0 })), Ln = En(P({}, kn, { relatedTarget: 0 })), Rn = En(P({}, Dn, {
		animationName: 0,
		elapsedTime: 0,
		pseudoElement: 0
	})), zn = En(P({}, Dn, { clipboardData: function(e) {
		return "clipboardData" in e ? e.clipboardData : window.clipboardData;
	} })), Bn = En(P({}, Dn, { data: 0 })), Vn = {
		Esc: "Escape",
		Spacebar: " ",
		Left: "ArrowLeft",
		Up: "ArrowUp",
		Right: "ArrowRight",
		Down: "ArrowDown",
		Del: "Delete",
		Win: "OS",
		Menu: "ContextMenu",
		Apps: "ContextMenu",
		Scroll: "ScrollLock",
		MozPrintableKey: "Unidentified"
	}, Hn = {
		8: "Backspace",
		9: "Tab",
		12: "Clear",
		13: "Enter",
		16: "Shift",
		17: "Control",
		18: "Alt",
		19: "Pause",
		20: "CapsLock",
		27: "Escape",
		32: " ",
		33: "PageUp",
		34: "PageDown",
		35: "End",
		36: "Home",
		37: "ArrowLeft",
		38: "ArrowUp",
		39: "ArrowRight",
		40: "ArrowDown",
		45: "Insert",
		46: "Delete",
		112: "F1",
		113: "F2",
		114: "F3",
		115: "F4",
		116: "F5",
		117: "F6",
		118: "F7",
		119: "F8",
		120: "F9",
		121: "F10",
		122: "F11",
		123: "F12",
		144: "NumLock",
		145: "ScrollLock",
		224: "Meta"
	}, Un = {
		Alt: "altKey",
		Control: "ctrlKey",
		Meta: "metaKey",
		Shift: "shiftKey"
	};
	function Wn(e) {
		var t = this.nativeEvent;
		return t.getModifierState ? t.getModifierState(e) : (e = Un[e]) ? !!t[e] : !1;
	}
	function Gn() {
		return Wn;
	}
	var Kn = En(P({}, kn, {
		key: function(e) {
			if (e.key) {
				var t = Vn[e.key] || e.key;
				if (t !== "Unidentified") return t;
			}
			return e.type === "keypress" ? (e = Cn(e), e === 13 ? "Enter" : String.fromCharCode(e)) : e.type === "keydown" || e.type === "keyup" ? Hn[e.keyCode] || "Unidentified" : "";
		},
		code: 0,
		location: 0,
		ctrlKey: 0,
		shiftKey: 0,
		altKey: 0,
		metaKey: 0,
		repeat: 0,
		locale: 0,
		getModifierState: Gn,
		charCode: function(e) {
			return e.type === "keypress" ? Cn(e) : 0;
		},
		keyCode: function(e) {
			return e.type === "keydown" || e.type === "keyup" ? e.keyCode : 0;
		},
		which: function(e) {
			return e.type === "keypress" ? Cn(e) : e.type === "keydown" || e.type === "keyup" ? e.keyCode : 0;
		}
	})), qn = En(P({}, Pn, {
		pointerId: 0,
		width: 0,
		height: 0,
		pressure: 0,
		tangentialPressure: 0,
		tiltX: 0,
		tiltY: 0,
		twist: 0,
		pointerType: 0,
		isPrimary: 0
	})), Jn = En(P({}, kn, {
		touches: 0,
		targetTouches: 0,
		changedTouches: 0,
		altKey: 0,
		metaKey: 0,
		ctrlKey: 0,
		shiftKey: 0,
		getModifierState: Gn
	})), Yn = En(P({}, Dn, {
		propertyName: 0,
		elapsedTime: 0,
		pseudoElement: 0
	})), Xn = En(P({}, Pn, {
		deltaX: function(e) {
			return "deltaX" in e ? e.deltaX : "wheelDeltaX" in e ? -e.wheelDeltaX : 0;
		},
		deltaY: function(e) {
			return "deltaY" in e ? e.deltaY : "wheelDeltaY" in e ? -e.wheelDeltaY : "wheelDelta" in e ? -e.wheelDelta : 0;
		},
		deltaZ: 0,
		deltaMode: 0
	})), Zn = [
		9,
		13,
		27,
		32
	], Qn = u && "CompositionEvent" in window, $n = null;
	u && "documentMode" in document && ($n = document.documentMode);
	var er = u && "TextEvent" in window && !$n, tr = u && (!Qn || $n && 8 < $n && 11 >= $n), nr = " ", rr = !1;
	function ir(e, t) {
		switch (e) {
			case "keyup": return Zn.indexOf(t.keyCode) !== -1;
			case "keydown": return t.keyCode !== 229;
			case "keypress":
			case "mousedown":
			case "focusout": return !0;
			default: return !1;
		}
	}
	function ar(e) {
		return e = e.detail, typeof e == "object" && "data" in e ? e.data : null;
	}
	var or = !1;
	function sr(e, t) {
		switch (e) {
			case "compositionend": return ar(t);
			case "keypress": return t.which === 32 ? (rr = !0, nr) : null;
			case "textInput": return e = t.data, e === nr && rr ? null : e;
			default: return null;
		}
	}
	function cr(e, t) {
		if (or) return e === "compositionend" || !Qn && ir(e, t) ? (e = Sn(), xn = bn = yn = null, or = !1, e) : null;
		switch (e) {
			case "paste": return null;
			case "keypress":
				if (!(t.ctrlKey || t.altKey || t.metaKey) || t.ctrlKey && t.altKey) {
					if (t.char && 1 < t.char.length) return t.char;
					if (t.which) return String.fromCharCode(t.which);
				}
				return null;
			case "compositionend": return tr && t.locale !== "ko" ? null : t.data;
			default: return null;
		}
	}
	var lr = {
		color: !0,
		date: !0,
		datetime: !0,
		"datetime-local": !0,
		email: !0,
		month: !0,
		number: !0,
		password: !0,
		range: !0,
		search: !0,
		tel: !0,
		text: !0,
		time: !0,
		url: !0,
		week: !0
	};
	function ur(e) {
		var t = e && e.nodeName && e.nodeName.toLowerCase();
		return t === "input" ? !!lr[e.type] : t === "textarea";
	}
	function dr(e, t, n, r) {
		Ge(r), t = di(t, "onChange"), 0 < t.length && (n = new On("onChange", "change", null, n, r), e.push({
			event: n,
			listeners: t
		}));
	}
	var fr = null, pr = null;
	function mr(e) {
		ii(e, 0);
	}
	function hr(e) {
		if (me(Ri(e))) return e;
	}
	function gr(e, t) {
		if (e === "change") return t;
	}
	var _r = !1;
	if (u) {
		var vr;
		if (u) {
			var yr = "oninput" in document;
			if (!yr) {
				var br = document.createElement("div");
				br.setAttribute("oninput", "return;"), yr = typeof br.oninput == "function";
			}
			vr = yr;
		} else vr = !1;
		_r = vr && (!document.documentMode || 9 < document.documentMode);
	}
	function xr() {
		fr && (fr.detachEvent("onpropertychange", Sr), pr = fr = null);
	}
	function Sr(e) {
		if (e.propertyName === "value" && hr(pr)) {
			var t = [];
			dr(t, pr, e, Be(e)), Xe(mr, t);
		}
	}
	function Cr(e, t, n) {
		e === "focusin" ? (xr(), fr = t, pr = n, fr.attachEvent("onpropertychange", Sr)) : e === "focusout" && xr();
	}
	function wr(e) {
		if (e === "selectionchange" || e === "keyup" || e === "keydown") return hr(pr);
	}
	function Tr(e, t) {
		if (e === "click") return hr(t);
	}
	function Er(e, t) {
		if (e === "input" || e === "change") return hr(t);
	}
	function Dr(e, t) {
		return e === t && (e !== 0 || 1 / e == 1 / t) || e !== e && t !== t;
	}
	var Or = typeof Object.is == "function" ? Object.is : Dr;
	function kr(e, t) {
		if (Or(e, t)) return !0;
		if (typeof e != "object" || !e || typeof t != "object" || !t) return !1;
		var n = Object.keys(e), r = Object.keys(t);
		if (n.length !== r.length) return !1;
		for (r = 0; r < n.length; r++) {
			var i = n[r];
			if (!d.call(t, i) || !Or(e[i], t[i])) return !1;
		}
		return !0;
	}
	function Ar(e) {
		for (; e && e.firstChild;) e = e.firstChild;
		return e;
	}
	function jr(e, t) {
		var n = Ar(e);
		e = 0;
		for (var r; n;) {
			if (n.nodeType === 3) {
				if (r = e + n.textContent.length, e <= t && r >= t) return {
					node: n,
					offset: t - e
				};
				e = r;
			}
			a: {
				for (; n;) {
					if (n.nextSibling) {
						n = n.nextSibling;
						break a;
					}
					n = n.parentNode;
				}
				n = void 0;
			}
			n = Ar(n);
		}
	}
	function Mr(e, t) {
		return e && t ? e === t ? !0 : e && e.nodeType === 3 ? !1 : t && t.nodeType === 3 ? Mr(e, t.parentNode) : "contains" in e ? e.contains(t) : e.compareDocumentPosition ? !!(e.compareDocumentPosition(t) & 16) : !1 : !1;
	}
	function Nr() {
		for (var e = window, t = L(); t instanceof e.HTMLIFrameElement;) {
			try {
				var n = typeof t.contentWindow.location.href == "string";
			} catch {
				n = !1;
			}
			if (n) e = t.contentWindow;
			else break;
			t = L(e.document);
		}
		return t;
	}
	function Pr(e) {
		var t = e && e.nodeName && e.nodeName.toLowerCase();
		return t && (t === "input" && (e.type === "text" || e.type === "search" || e.type === "tel" || e.type === "url" || e.type === "password") || t === "textarea" || e.contentEditable === "true");
	}
	function Fr(e) {
		var t = Nr(), n = e.focusedElem, r = e.selectionRange;
		if (t !== n && n && n.ownerDocument && Mr(n.ownerDocument.documentElement, n)) {
			if (r !== null && Pr(n)) {
				if (t = r.start, e = r.end, e === void 0 && (e = t), "selectionStart" in n) n.selectionStart = t, n.selectionEnd = Math.min(e, n.value.length);
				else if (e = (t = n.ownerDocument || document) && t.defaultView || window, e.getSelection) {
					e = e.getSelection();
					var i = n.textContent.length, a = Math.min(r.start, i);
					r = r.end === void 0 ? a : Math.min(r.end, i), !e.extend && a > r && (i = r, r = a, a = i), i = jr(n, a);
					var o = jr(n, r);
					i && o && (e.rangeCount !== 1 || e.anchorNode !== i.node || e.anchorOffset !== i.offset || e.focusNode !== o.node || e.focusOffset !== o.offset) && (t = t.createRange(), t.setStart(i.node, i.offset), e.removeAllRanges(), a > r ? (e.addRange(t), e.extend(o.node, o.offset)) : (t.setEnd(o.node, o.offset), e.addRange(t)));
				}
			}
			for (t = [], e = n; e = e.parentNode;) e.nodeType === 1 && t.push({
				element: e,
				left: e.scrollLeft,
				top: e.scrollTop
			});
			for (typeof n.focus == "function" && n.focus(), n = 0; n < t.length; n++) e = t[n], e.element.scrollLeft = e.left, e.element.scrollTop = e.top;
		}
	}
	var Ir = u && "documentMode" in document && 11 >= document.documentMode, Lr = null, Rr = null, zr = null, Br = !1;
	function Vr(e, t, n) {
		var r = n.window === n ? n.document : n.nodeType === 9 ? n : n.ownerDocument;
		Br || Lr == null || Lr !== L(r) || (r = Lr, "selectionStart" in r && Pr(r) ? r = {
			start: r.selectionStart,
			end: r.selectionEnd
		} : (r = (r.ownerDocument && r.ownerDocument.defaultView || window).getSelection(), r = {
			anchorNode: r.anchorNode,
			anchorOffset: r.anchorOffset,
			focusNode: r.focusNode,
			focusOffset: r.focusOffset
		}), zr && kr(zr, r) || (zr = r, r = di(Rr, "onSelect"), 0 < r.length && (t = new On("onSelect", "select", null, t, n), e.push({
			event: t,
			listeners: r
		}), t.target = Lr)));
	}
	function Hr(e, t) {
		var n = {};
		return n[e.toLowerCase()] = t.toLowerCase(), n["Webkit" + e] = "webkit" + t, n["Moz" + e] = "moz" + t, n;
	}
	var Ur = {
		animationend: Hr("Animation", "AnimationEnd"),
		animationiteration: Hr("Animation", "AnimationIteration"),
		animationstart: Hr("Animation", "AnimationStart"),
		transitionend: Hr("Transition", "TransitionEnd")
	}, Wr = {}, Gr = {};
	u && (Gr = document.createElement("div").style, "AnimationEvent" in window || (delete Ur.animationend.animation, delete Ur.animationiteration.animation, delete Ur.animationstart.animation), "TransitionEvent" in window || delete Ur.transitionend.transition);
	function Kr(e) {
		if (Wr[e]) return Wr[e];
		if (!Ur[e]) return e;
		var t = Ur[e], n;
		for (n in t) if (t.hasOwnProperty(n) && n in Gr) return Wr[e] = t[n];
		return e;
	}
	var qr = Kr("animationend"), U = Kr("animationiteration"), Jr = Kr("animationstart"), Yr = Kr("transitionend"), Xr = /* @__PURE__ */ new Map(), Zr = "abort auxClick cancel canPlay canPlayThrough click close contextMenu copy cut drag dragEnd dragEnter dragExit dragLeave dragOver dragStart drop durationChange emptied encrypted ended error gotPointerCapture input invalid keyDown keyPress keyUp load loadedData loadedMetadata loadStart lostPointerCapture mouseDown mouseMove mouseOut mouseOver mouseUp paste pause play playing pointerCancel pointerDown pointerMove pointerOut pointerOver pointerUp progress rateChange reset resize seeked seeking stalled submit suspend timeUpdate touchCancel touchEnd touchStart volumeChange scroll toggle touchMove waiting wheel".split(" ");
	function Qr(e, t) {
		Xr.set(e, t), c(t, [e]);
	}
	for (var $r = 0; $r < Zr.length; $r++) {
		var ei = Zr[$r];
		Qr(ei.toLowerCase(), "on" + (ei[0].toUpperCase() + ei.slice(1)));
	}
	Qr(qr, "onAnimationEnd"), Qr(U, "onAnimationIteration"), Qr(Jr, "onAnimationStart"), Qr("dblclick", "onDoubleClick"), Qr("focusin", "onFocus"), Qr("focusout", "onBlur"), Qr(Yr, "onTransitionEnd"), l("onMouseEnter", ["mouseout", "mouseover"]), l("onMouseLeave", ["mouseout", "mouseover"]), l("onPointerEnter", ["pointerout", "pointerover"]), l("onPointerLeave", ["pointerout", "pointerover"]), c("onChange", "change click focusin focusout input keydown keyup selectionchange".split(" ")), c("onSelect", "focusout contextmenu dragend focusin keydown keyup mousedown mouseup selectionchange".split(" ")), c("onBeforeInput", [
		"compositionend",
		"keypress",
		"textInput",
		"paste"
	]), c("onCompositionEnd", "compositionend focusout keydown keypress keyup mousedown".split(" ")), c("onCompositionStart", "compositionstart focusout keydown keypress keyup mousedown".split(" ")), c("onCompositionUpdate", "compositionupdate focusout keydown keypress keyup mousedown".split(" "));
	var ti = "abort canplay canplaythrough durationchange emptied encrypted ended error loadeddata loadedmetadata loadstart pause play playing progress ratechange resize seeked seeking stalled suspend timeupdate volumechange waiting".split(" "), ni = new Set("cancel close invalid load scroll toggle".split(" ").concat(ti));
	function ri(e, t, n) {
		var r = e.type || "unknown-event";
		e.currentTarget = n, st(r, t, void 0, e), e.currentTarget = null;
	}
	function ii(e, t) {
		t = !!(t & 4);
		for (var n = 0; n < e.length; n++) {
			var r = e[n], i = r.event;
			r = r.listeners;
			a: {
				var a = void 0;
				if (t) for (var o = r.length - 1; 0 <= o; o--) {
					var s = r[o], c = s.instance, l = s.currentTarget;
					if (s = s.listener, c !== a && i.isPropagationStopped()) break a;
					ri(i, s, l), a = c;
				}
				else for (o = 0; o < r.length; o++) {
					if (s = r[o], c = s.instance, l = s.currentTarget, s = s.listener, c !== a && i.isPropagationStopped()) break a;
					ri(i, s, l), a = c;
				}
			}
		}
		if (rt) throw e = it, rt = !1, it = null, e;
	}
	function W(e, t) {
		var n = t[Ni];
		n === void 0 && (n = t[Ni] = /* @__PURE__ */ new Set());
		var r = e + "__bubble";
		n.has(r) || (ci(t, e, 2, !1), n.add(r));
	}
	function ai(e, t, n) {
		var r = 0;
		t && (r |= 4), ci(n, e, r, t);
	}
	var oi = "_reactListening" + Math.random().toString(36).slice(2);
	function si(e) {
		if (!e[oi]) {
			e[oi] = !0, o.forEach(function(t) {
				t !== "selectionchange" && (ni.has(t) || ai(t, !1, e), ai(t, !0, e));
			});
			var t = e.nodeType === 9 ? e : e.ownerDocument;
			t === null || t[oi] || (t[oi] = !0, ai("selectionchange", !1, t));
		}
	}
	function ci(e, t, n, r) {
		switch (vn(t)) {
			case 1:
				var i = pn;
				break;
			case 4:
				i = mn;
				break;
			default: i = hn;
		}
		n = i.bind(null, t, n, e), i = void 0, !Qe || t !== "touchstart" && t !== "touchmove" && t !== "wheel" || (i = !0), r ? i === void 0 ? e.addEventListener(t, n, !0) : e.addEventListener(t, n, {
			capture: !0,
			passive: i
		}) : i === void 0 ? e.addEventListener(t, n, !1) : e.addEventListener(t, n, { passive: i });
	}
	function li(e, t, n, r, i) {
		var a = r;
		if (!(t & 1) && !(t & 2) && r !== null) a: for (;;) {
			if (r === null) return;
			var o = r.tag;
			if (o === 3 || o === 4) {
				var s = r.stateNode.containerInfo;
				if (s === i || s.nodeType === 8 && s.parentNode === i) break;
				if (o === 4) for (o = r.return; o !== null;) {
					var c = o.tag;
					if ((c === 3 || c === 4) && (c = o.stateNode.containerInfo, c === i || c.nodeType === 8 && c.parentNode === i)) return;
					o = o.return;
				}
				for (; s !== null;) {
					if (o = Ii(s), o === null) return;
					if (c = o.tag, c === 5 || c === 6) {
						r = a = o;
						continue a;
					}
					s = s.parentNode;
				}
			}
			r = r.return;
		}
		Xe(function() {
			var r = a, i = Be(n), o = [];
			a: {
				var s = Xr.get(e);
				if (s !== void 0) {
					var c = On, l = e;
					switch (e) {
						case "keypress": if (Cn(n) === 0) break a;
						case "keydown":
						case "keyup":
							c = Kn;
							break;
						case "focusin":
							l = "focus", c = Ln;
							break;
						case "focusout":
							l = "blur", c = Ln;
							break;
						case "beforeblur":
						case "afterblur":
							c = Ln;
							break;
						case "click": if (n.button === 2) break a;
						case "auxclick":
						case "dblclick":
						case "mousedown":
						case "mousemove":
						case "mouseup":
						case "mouseout":
						case "mouseover":
						case "contextmenu":
							c = Fn;
							break;
						case "drag":
						case "dragend":
						case "dragenter":
						case "dragexit":
						case "dragleave":
						case "dragover":
						case "dragstart":
						case "drop":
							c = In;
							break;
						case "touchcancel":
						case "touchend":
						case "touchmove":
						case "touchstart":
							c = Jn;
							break;
						case qr:
						case U:
						case Jr:
							c = Rn;
							break;
						case Yr:
							c = Yn;
							break;
						case "scroll":
							c = An;
							break;
						case "wheel":
							c = Xn;
							break;
						case "copy":
						case "cut":
						case "paste":
							c = zn;
							break;
						case "gotpointercapture":
						case "lostpointercapture":
						case "pointercancel":
						case "pointerdown":
						case "pointermove":
						case "pointerout":
						case "pointerover":
						case "pointerup": c = qn;
					}
					var u = !!(t & 4), d = !u && e === "scroll", f = u ? s === null ? null : s + "Capture" : s;
					u = [];
					for (var p = r, m; p !== null;) {
						m = p;
						var h = m.stateNode;
						if (m.tag === 5 && h !== null && (m = h, f !== null && (h = Ze(p, f), h != null && u.push(ui(p, h, m)))), d) break;
						p = p.return;
					}
					0 < u.length && (s = new c(s, l, null, n, i), o.push({
						event: s,
						listeners: u
					}));
				}
			}
			if (!(t & 7)) {
				a: {
					if (s = e === "mouseover" || e === "pointerover", c = e === "mouseout" || e === "pointerout", s && n !== ze && (l = n.relatedTarget || n.fromElement) && (Ii(l) || l[Mi])) break a;
					if ((c || s) && (s = i.window === i ? i : (s = i.ownerDocument) ? s.defaultView || s.parentWindow : window, c ? (l = n.relatedTarget || n.toElement, c = r, l = l ? Ii(l) : null, l !== null && (d = R(l), l !== d || l.tag !== 5 && l.tag !== 6) && (l = null)) : (c = null, l = r), c !== l)) {
						if (u = Fn, h = "onMouseLeave", f = "onMouseEnter", p = "mouse", (e === "pointerout" || e === "pointerover") && (u = qn, h = "onPointerLeave", f = "onPointerEnter", p = "pointer"), d = c == null ? s : Ri(c), m = l == null ? s : Ri(l), s = new u(h, p + "leave", c, n, i), s.target = d, s.relatedTarget = m, h = null, Ii(i) === r && (u = new u(f, p + "enter", l, n, i), u.target = m, u.relatedTarget = d, h = u), d = h, c && l) b: {
							for (u = c, f = l, p = 0, m = u; m; m = fi(m)) p++;
							for (m = 0, h = f; h; h = fi(h)) m++;
							for (; 0 < p - m;) u = fi(u), p--;
							for (; 0 < m - p;) f = fi(f), m--;
							for (; p--;) {
								if (u === f || f !== null && u === f.alternate) break b;
								u = fi(u), f = fi(f);
							}
							u = null;
						}
						else u = null;
						c !== null && pi(o, s, c, u, !1), l !== null && d !== null && pi(o, d, l, u, !0);
					}
				}
				a: {
					if (s = r ? Ri(r) : window, c = s.nodeName && s.nodeName.toLowerCase(), c === "select" || c === "input" && s.type === "file") var g = gr;
					else if (ur(s)) {
						if (_r) g = Er;
						else {
							g = wr;
							var _ = Cr;
						}
					} else (c = s.nodeName) && c.toLowerCase() === "input" && (s.type === "checkbox" || s.type === "radio") && (g = Tr);
					if (g &&= g(e, r)) {
						dr(o, g, n, i);
						break a;
					}
					_ && _(e, s, r), e === "focusout" && (_ = s._wrapperState) && _.controlled && s.type === "number" && be(s, "number", s.value);
				}
				switch (_ = r ? Ri(r) : window, e) {
					case "focusin":
						(ur(_) || _.contentEditable === "true") && (Lr = _, Rr = r, zr = null);
						break;
					case "focusout":
						zr = Rr = Lr = null;
						break;
					case "mousedown":
						Br = !0;
						break;
					case "contextmenu":
					case "mouseup":
					case "dragend":
						Br = !1, Vr(o, n, i);
						break;
					case "selectionchange": if (Ir) break;
					case "keydown":
					case "keyup": Vr(o, n, i);
				}
				var v;
				if (Qn) b: {
					switch (e) {
						case "compositionstart":
							var y = "onCompositionStart";
							break b;
						case "compositionend":
							y = "onCompositionEnd";
							break b;
						case "compositionupdate":
							y = "onCompositionUpdate";
							break b;
					}
					y = void 0;
				}
				else or ? ir(e, n) && (y = "onCompositionEnd") : e === "keydown" && n.keyCode === 229 && (y = "onCompositionStart");
				y && (tr && n.locale !== "ko" && (or || y !== "onCompositionStart" ? y === "onCompositionEnd" && or && (v = Sn()) : (yn = i, bn = "value" in yn ? yn.value : yn.textContent, or = !0)), _ = di(r, y), 0 < _.length && (y = new Bn(y, e, null, n, i), o.push({
					event: y,
					listeners: _
				}), v ? y.data = v : (v = ar(n), v !== null && (y.data = v)))), (v = er ? sr(e, n) : cr(e, n)) && (r = di(r, "onBeforeInput"), 0 < r.length && (i = new Bn("onBeforeInput", "beforeinput", null, n, i), o.push({
					event: i,
					listeners: r
				}), i.data = v));
			}
			ii(o, t);
		});
	}
	function ui(e, t, n) {
		return {
			instance: e,
			listener: t,
			currentTarget: n
		};
	}
	function di(e, t) {
		for (var n = t + "Capture", r = []; e !== null;) {
			var i = e, a = i.stateNode;
			i.tag === 5 && a !== null && (i = a, a = Ze(e, n), a != null && r.unshift(ui(e, a, i)), a = Ze(e, t), a != null && r.push(ui(e, a, i))), e = e.return;
		}
		return r;
	}
	function fi(e) {
		if (e === null) return null;
		do
			e = e.return;
		while (e && e.tag !== 5);
		return e || null;
	}
	function pi(e, t, n, r, i) {
		for (var a = t._reactName, o = []; n !== null && n !== r;) {
			var s = n, c = s.alternate, l = s.stateNode;
			if (c !== null && c === r) break;
			s.tag === 5 && l !== null && (s = l, i ? (c = Ze(n, a), c != null && o.unshift(ui(n, c, s))) : i || (c = Ze(n, a), c != null && o.push(ui(n, c, s)))), n = n.return;
		}
		o.length !== 0 && e.push({
			event: t,
			listeners: o
		});
	}
	var mi = /\r\n?/g, hi = /\u0000|\uFFFD/g;
	function gi(e) {
		return (typeof e == "string" ? e : "" + e).replace(mi, "\n").replace(hi, "");
	}
	function _i(e, t, n) {
		if (t = gi(t), gi(e) !== t && n) throw Error(a(425));
	}
	function vi() {}
	var yi = null, bi = null;
	function xi(e, t) {
		return e === "textarea" || e === "noscript" || typeof t.children == "string" || typeof t.children == "number" || typeof t.dangerouslySetInnerHTML == "object" && t.dangerouslySetInnerHTML !== null && t.dangerouslySetInnerHTML.__html != null;
	}
	var Si = typeof setTimeout == "function" ? setTimeout : void 0, Ci = typeof clearTimeout == "function" ? clearTimeout : void 0, wi = typeof Promise == "function" ? Promise : void 0, Ti = typeof queueMicrotask == "function" ? queueMicrotask : wi === void 0 ? Si : function(e) {
		return wi.resolve(null).then(e).catch(Ei);
	};
	function Ei(e) {
		setTimeout(function() {
			throw e;
		});
	}
	function Di(e, t) {
		var n = t, r = 0;
		do {
			var i = n.nextSibling;
			if (e.removeChild(n), i && i.nodeType === 8) {
				if (n = i.data, n === "/$") {
					if (r === 0) {
						e.removeChild(i), un(t);
						return;
					}
					r--;
				} else n !== "$" && n !== "$?" && n !== "$!" || r++;
			}
			n = i;
		} while (n);
		un(t);
	}
	function Oi(e) {
		for (; e != null; e = e.nextSibling) {
			var t = e.nodeType;
			if (t === 1 || t === 3) break;
			if (t === 8) {
				if (t = e.data, t === "$" || t === "$!" || t === "$?") break;
				if (t === "/$") return null;
			}
		}
		return e;
	}
	function ki(e) {
		e = e.previousSibling;
		for (var t = 0; e;) {
			if (e.nodeType === 8) {
				var n = e.data;
				if (n === "$" || n === "$!" || n === "$?") {
					if (t === 0) return e;
					t--;
				} else n === "/$" && t++;
			}
			e = e.previousSibling;
		}
		return null;
	}
	var Ai = Math.random().toString(36).slice(2), G = "__reactFiber$" + Ai, ji = "__reactProps$" + Ai, Mi = "__reactContainer$" + Ai, Ni = "__reactEvents$" + Ai, Pi = "__reactListeners$" + Ai, Fi = "__reactHandles$" + Ai;
	function Ii(e) {
		var t = e[G];
		if (t) return t;
		for (var n = e.parentNode; n;) {
			if (t = n[Mi] || n[G]) {
				if (n = t.alternate, t.child !== null || n !== null && n.child !== null) for (e = ki(e); e !== null;) {
					if (n = e[G]) return n;
					e = ki(e);
				}
				return t;
			}
			e = n, n = e.parentNode;
		}
		return null;
	}
	function Li(e) {
		return e = e[G] || e[Mi], !e || e.tag !== 5 && e.tag !== 6 && e.tag !== 13 && e.tag !== 3 ? null : e;
	}
	function Ri(e) {
		if (e.tag === 5 || e.tag === 6) return e.stateNode;
		throw Error(a(33));
	}
	function zi(e) {
		return e[ji] || null;
	}
	var Bi = [], Vi = -1;
	function Hi(e) {
		return { current: e };
	}
	function K(e) {
		0 > Vi || (e.current = Bi[Vi], Bi[Vi] = null, Vi--);
	}
	function q(e, t) {
		Vi++, Bi[Vi] = e.current, e.current = t;
	}
	var Ui = {}, Wi = Hi(Ui), J = Hi(!1), Gi = Ui;
	function Ki(e, t) {
		var n = e.type.contextTypes;
		if (!n) return Ui;
		var r = e.stateNode;
		if (r && r.__reactInternalMemoizedUnmaskedChildContext === t) return r.__reactInternalMemoizedMaskedChildContext;
		var i = {}, a;
		for (a in n) i[a] = t[a];
		return r && (e = e.stateNode, e.__reactInternalMemoizedUnmaskedChildContext = t, e.__reactInternalMemoizedMaskedChildContext = i), i;
	}
	function qi(e) {
		return e = e.childContextTypes, e != null;
	}
	function Ji() {
		K(J), K(Wi);
	}
	function Yi(e, t, n) {
		if (Wi.current !== Ui) throw Error(a(168));
		q(Wi, t), q(J, n);
	}
	function Xi(e, t, n) {
		var r = e.stateNode;
		if (t = t.childContextTypes, typeof r.getChildContext != "function") return n;
		for (var i in r = r.getChildContext(), r) if (!(i in t)) throw Error(a(108, de(e) || "Unknown", i));
		return P({}, n, r);
	}
	function Zi(e) {
		return e = (e = e.stateNode) && e.__reactInternalMemoizedMergedChildContext || Ui, Gi = Wi.current, q(Wi, e), q(J, J.current), !0;
	}
	function Qi(e, t, n) {
		var r = e.stateNode;
		if (!r) throw Error(a(169));
		n ? (e = Xi(e, t, Gi), r.__reactInternalMemoizedMergedChildContext = e, K(J), K(Wi), q(Wi, e)) : K(J), q(J, n);
	}
	var $i = null, ea = !1, ta = !1;
	function na(e) {
		$i === null ? $i = [e] : $i.push(e);
	}
	function ra(e) {
		ea = !0, na(e);
	}
	function ia() {
		if (!ta && $i !== null) {
			ta = !0;
			var e = 0, t = z;
			try {
				var n = $i;
				for (z = 1; e < n.length; e++) {
					var r = n[e];
					do
						r = r(!0);
					while (r !== null);
				}
				$i = null, ea = !1;
			} catch (t) {
				throw $i !== null && ($i = $i.slice(e + 1)), pt(yt, ia), t;
			} finally {
				z = t, ta = !1;
			}
		}
		return null;
	}
	var aa = [], oa = 0, sa = null, ca = 0, la = [], ua = 0, da = null, fa = 1, pa = "";
	function ma(e, t) {
		aa[oa++] = ca, aa[oa++] = sa, sa = e, ca = t;
	}
	function ha(e, t, n) {
		la[ua++] = fa, la[ua++] = pa, la[ua++] = da, da = e;
		var r = fa;
		e = pa;
		var i = 32 - Dt(r) - 1;
		r &= ~(1 << i), n += 1;
		var a = 32 - Dt(t) + i;
		if (30 < a) {
			var o = i - i % 5;
			a = (r & (1 << o) - 1).toString(32), r >>= o, i -= o, fa = 1 << 32 - Dt(t) + i | n << i | r, pa = a + e;
		} else fa = 1 << a | n << i | r, pa = e;
	}
	function ga(e) {
		e.return !== null && (ma(e, 1), ha(e, 1, 0));
	}
	function _a(e) {
		for (; e === sa;) sa = aa[--oa], aa[oa] = null, ca = aa[--oa], aa[oa] = null;
		for (; e === da;) da = la[--ua], la[ua] = null, pa = la[--ua], la[ua] = null, fa = la[--ua], la[ua] = null;
	}
	var va = null, ya = null, Y = !1, ba = null;
	function xa(e, t) {
		var n = Kl(5, null, null, 0);
		n.elementType = "DELETED", n.stateNode = t, n.return = e, t = e.deletions, t === null ? (e.deletions = [n], e.flags |= 16) : t.push(n);
	}
	function Sa(e, t) {
		switch (e.tag) {
			case 5:
				var n = e.type;
				return t = t.nodeType !== 1 || n.toLowerCase() !== t.nodeName.toLowerCase() ? null : t, t !== null && (e.stateNode = t, va = e, ya = Oi(t.firstChild), !0);
			case 6: return t = e.pendingProps === "" || t.nodeType !== 3 ? null : t, t !== null && (e.stateNode = t, va = e, ya = null, !0);
			case 13: return t = t.nodeType === 8 ? t : null, t !== null && (n = da === null ? null : {
				id: fa,
				overflow: pa
			}, e.memoizedState = {
				dehydrated: t,
				treeContext: n,
				retryLane: 1073741824
			}, n = Kl(18, null, null, 0), n.stateNode = t, n.return = e, e.child = n, va = e, ya = null, !0);
			default: return !1;
		}
	}
	function Ca(e) {
		return !!(e.mode & 1) && !(e.flags & 128);
	}
	function wa(e) {
		if (Y) {
			var t = ya;
			if (t) {
				var n = t;
				if (!Sa(e, t)) {
					if (Ca(e)) throw Error(a(418));
					t = Oi(n.nextSibling);
					var r = va;
					t && Sa(e, t) ? xa(r, n) : (e.flags = e.flags & -4097 | 2, Y = !1, va = e);
				}
			} else {
				if (Ca(e)) throw Error(a(418));
				e.flags = e.flags & -4097 | 2, Y = !1, va = e;
			}
		}
	}
	function Ta(e) {
		for (e = e.return; e !== null && e.tag !== 5 && e.tag !== 3 && e.tag !== 13;) e = e.return;
		va = e;
	}
	function Ea(e) {
		if (e !== va) return !1;
		if (!Y) return Ta(e), Y = !0, !1;
		var t;
		if ((t = e.tag !== 3) && !(t = e.tag !== 5) && (t = e.type, t = t !== "head" && t !== "body" && !xi(e.type, e.memoizedProps)), t &&= ya) {
			if (Ca(e)) throw Da(), Error(a(418));
			for (; t;) xa(e, t), t = Oi(t.nextSibling);
		}
		if (Ta(e), e.tag === 13) {
			if (e = e.memoizedState, e = e === null ? null : e.dehydrated, !e) throw Error(a(317));
			a: {
				for (e = e.nextSibling, t = 0; e;) {
					if (e.nodeType === 8) {
						var n = e.data;
						if (n === "/$") {
							if (t === 0) {
								ya = Oi(e.nextSibling);
								break a;
							}
							t--;
						} else n !== "$" && n !== "$!" && n !== "$?" || t++;
					}
					e = e.nextSibling;
				}
				ya = null;
			}
		} else ya = va ? Oi(e.stateNode.nextSibling) : null;
		return !0;
	}
	function Da() {
		for (var e = ya; e;) e = Oi(e.nextSibling);
	}
	function Oa() {
		ya = va = null, Y = !1;
	}
	function ka(e) {
		ba === null ? ba = [e] : ba.push(e);
	}
	var Aa = C.ReactCurrentBatchConfig;
	function ja(e, t, n) {
		if (e = n.ref, e !== null && typeof e != "function" && typeof e != "object") {
			if (n._owner) {
				if (n = n._owner, n) {
					if (n.tag !== 1) throw Error(a(309));
					var r = n.stateNode;
				}
				if (!r) throw Error(a(147, e));
				var i = r, o = "" + e;
				return t !== null && t.ref !== null && typeof t.ref == "function" && t.ref._stringRef === o ? t.ref : (t = function(e) {
					var t = i.refs;
					e === null ? delete t[o] : t[o] = e;
				}, t._stringRef = o, t);
			}
			if (typeof e != "string") throw Error(a(284));
			if (!n._owner) throw Error(a(290, e));
		}
		return e;
	}
	function Ma(e, t) {
		throw e = Object.prototype.toString.call(t), Error(a(31, e === "[object Object]" ? "object with keys {" + Object.keys(t).join(", ") + "}" : e));
	}
	function Na(e) {
		var t = e._init;
		return t(e._payload);
	}
	function Pa(e) {
		function t(t, n) {
			if (e) {
				var r = t.deletions;
				r === null ? (t.deletions = [n], t.flags |= 16) : r.push(n);
			}
		}
		function n(n, r) {
			if (!e) return null;
			for (; r !== null;) t(n, r), r = r.sibling;
			return null;
		}
		function r(e, t) {
			for (e = /* @__PURE__ */ new Map(); t !== null;) t.key === null ? e.set(t.index, t) : e.set(t.key, t), t = t.sibling;
			return e;
		}
		function i(e, t) {
			return e = Yl(e, t), e.index = 0, e.sibling = null, e;
		}
		function o(t, n, r) {
			return t.index = r, e ? (r = t.alternate, r === null ? (t.flags |= 2, n) : (r = r.index, r < n ? (t.flags |= 2, n) : r)) : (t.flags |= 1048576, n);
		}
		function s(t) {
			return e && t.alternate === null && (t.flags |= 2), t;
		}
		function c(e, t, n, r) {
			return t === null || t.tag !== 6 ? (t = $l(n, e.mode, r), t.return = e, t) : (t = i(t, n), t.return = e, t);
		}
		function l(e, t, n, r) {
			var a = n.type;
			return a === E ? d(e, t, n.props.children, r, n.key) : t !== null && (t.elementType === a || typeof a == "object" && a && a.$$typeof === N && Na(a) === t.type) ? (r = i(t, n.props), r.ref = ja(e, t, n), r.return = e, r) : (r = Xl(n.type, n.key, n.props, null, e.mode, r), r.ref = ja(e, t, n), r.return = e, r);
		}
		function u(e, t, n, r) {
			return t === null || t.tag !== 4 || t.stateNode.containerInfo !== n.containerInfo || t.stateNode.implementation !== n.implementation ? (t = eu(n, e.mode, r), t.return = e, t) : (t = i(t, n.children || []), t.return = e, t);
		}
		function d(e, t, n, r, a) {
			return t === null || t.tag !== 7 ? (t = Zl(n, e.mode, r, a), t.return = e, t) : (t = i(t, n), t.return = e, t);
		}
		function f(e, t, n) {
			if (typeof t == "string" && t !== "" || typeof t == "number") return t = $l("" + t, e.mode, n), t.return = e, t;
			if (typeof t == "object" && t) {
				switch (t.$$typeof) {
					case w: return n = Xl(t.type, t.key, t.props, null, e.mode, n), n.ref = ja(e, null, t), n.return = e, n;
					case T: return t = eu(t, e.mode, n), t.return = e, t;
					case N:
						var r = t._init;
						return f(e, r(t._payload), n);
				}
				if (xe(t) || ie(t)) return t = Zl(t, e.mode, n, null), t.return = e, t;
				Ma(e, t);
			}
			return null;
		}
		function p(e, t, n, r) {
			var i = t === null ? null : t.key;
			if (typeof n == "string" && n !== "" || typeof n == "number") return i === null ? c(e, t, "" + n, r) : null;
			if (typeof n == "object" && n) {
				switch (n.$$typeof) {
					case w: return n.key === i ? l(e, t, n, r) : null;
					case T: return n.key === i ? u(e, t, n, r) : null;
					case N: return i = n._init, p(e, t, i(n._payload), r);
				}
				if (xe(n) || ie(n)) return i === null ? d(e, t, n, r, null) : null;
				Ma(e, n);
			}
			return null;
		}
		function m(e, t, n, r, i) {
			if (typeof r == "string" && r !== "" || typeof r == "number") return e = e.get(n) || null, c(t, e, "" + r, i);
			if (typeof r == "object" && r) {
				switch (r.$$typeof) {
					case w: return e = e.get(r.key === null ? n : r.key) || null, l(t, e, r, i);
					case T: return e = e.get(r.key === null ? n : r.key) || null, u(t, e, r, i);
					case N:
						var a = r._init;
						return m(e, t, n, a(r._payload), i);
				}
				if (xe(r) || ie(r)) return e = e.get(n) || null, d(t, e, r, i, null);
				Ma(t, r);
			}
			return null;
		}
		function h(i, a, s, c) {
			for (var l = null, u = null, d = a, h = a = 0, g = null; d !== null && h < s.length; h++) {
				d.index > h ? (g = d, d = null) : g = d.sibling;
				var _ = p(i, d, s[h], c);
				if (_ === null) {
					d === null && (d = g);
					break;
				}
				e && d && _.alternate === null && t(i, d), a = o(_, a, h), u === null ? l = _ : u.sibling = _, u = _, d = g;
			}
			if (h === s.length) return n(i, d), Y && ma(i, h), l;
			if (d === null) {
				for (; h < s.length; h++) d = f(i, s[h], c), d !== null && (a = o(d, a, h), u === null ? l = d : u.sibling = d, u = d);
				return Y && ma(i, h), l;
			}
			for (d = r(i, d); h < s.length; h++) g = m(d, i, h, s[h], c), g !== null && (e && g.alternate !== null && d.delete(g.key === null ? h : g.key), a = o(g, a, h), u === null ? l = g : u.sibling = g, u = g);
			return e && d.forEach(function(e) {
				return t(i, e);
			}), Y && ma(i, h), l;
		}
		function g(i, s, c, l) {
			var u = ie(c);
			if (typeof u != "function") throw Error(a(150));
			if (c = u.call(c), c == null) throw Error(a(151));
			for (var d = u = null, h = s, g = s = 0, _ = null, v = c.next(); h !== null && !v.done; g++, v = c.next()) {
				h.index > g ? (_ = h, h = null) : _ = h.sibling;
				var y = p(i, h, v.value, l);
				if (y === null) {
					h === null && (h = _);
					break;
				}
				e && h && y.alternate === null && t(i, h), s = o(y, s, g), d === null ? u = y : d.sibling = y, d = y, h = _;
			}
			if (v.done) return n(i, h), Y && ma(i, g), u;
			if (h === null) {
				for (; !v.done; g++, v = c.next()) v = f(i, v.value, l), v !== null && (s = o(v, s, g), d === null ? u = v : d.sibling = v, d = v);
				return Y && ma(i, g), u;
			}
			for (h = r(i, h); !v.done; g++, v = c.next()) v = m(h, i, g, v.value, l), v !== null && (e && v.alternate !== null && h.delete(v.key === null ? g : v.key), s = o(v, s, g), d === null ? u = v : d.sibling = v, d = v);
			return e && h.forEach(function(e) {
				return t(i, e);
			}), Y && ma(i, g), u;
		}
		function _(e, r, a, o) {
			if (typeof a == "object" && a && a.type === E && a.key === null && (a = a.props.children), typeof a == "object" && a) {
				switch (a.$$typeof) {
					case w:
						a: {
							for (var c = a.key, l = r; l !== null;) {
								if (l.key === c) {
									if (c = a.type, c === E) {
										if (l.tag === 7) {
											n(e, l.sibling), r = i(l, a.props.children), r.return = e, e = r;
											break a;
										}
									} else if (l.elementType === c || typeof c == "object" && c && c.$$typeof === N && Na(c) === l.type) {
										n(e, l.sibling), r = i(l, a.props), r.ref = ja(e, l, a), r.return = e, e = r;
										break a;
									}
									n(e, l);
									break;
								}
								t(e, l), l = l.sibling;
							}
							a.type === E ? (r = Zl(a.props.children, e.mode, o, a.key), r.return = e, e = r) : (o = Xl(a.type, a.key, a.props, null, e.mode, o), o.ref = ja(e, r, a), o.return = e, e = o);
						}
						return s(e);
					case T:
						a: {
							for (l = a.key; r !== null;) {
								if (r.key === l) {
									if (r.tag === 4 && r.stateNode.containerInfo === a.containerInfo && r.stateNode.implementation === a.implementation) {
										n(e, r.sibling), r = i(r, a.children || []), r.return = e, e = r;
										break a;
									}
									n(e, r);
									break;
								}
								t(e, r), r = r.sibling;
							}
							r = eu(a, e.mode, o), r.return = e, e = r;
						}
						return s(e);
					case N: return l = a._init, _(e, r, l(a._payload), o);
				}
				if (xe(a)) return h(e, r, a, o);
				if (ie(a)) return g(e, r, a, o);
				Ma(e, a);
			}
			return typeof a == "string" && a !== "" || typeof a == "number" ? (a = "" + a, r !== null && r.tag === 6 ? (n(e, r.sibling), r = i(r, a), r.return = e, e = r) : (n(e, r), r = $l(a, e.mode, o), r.return = e, e = r), s(e)) : n(e, r);
		}
		return _;
	}
	var Fa = Pa(!0), Ia = Pa(!1), La = Hi(null), Ra = null, za = null, Ba = null;
	function Va() {
		Ba = za = Ra = null;
	}
	function Ha(e) {
		var t = La.current;
		K(La), e._currentValue = t;
	}
	function Ua(e, t, n) {
		for (; e !== null;) {
			var r = e.alternate;
			if ((e.childLanes & t) === t ? r !== null && (r.childLanes & t) !== t && (r.childLanes |= t) : (e.childLanes |= t, r !== null && (r.childLanes |= t)), e === n) break;
			e = e.return;
		}
	}
	function Wa(e, t) {
		Ra = e, Ba = za = null, e = e.dependencies, e !== null && e.firstContext !== null && ((e.lanes & t) !== 0 && (Ms = !0), e.firstContext = null);
	}
	function Ga(e) {
		var t = e._currentValue;
		if (Ba !== e) {
			if (e = {
				context: e,
				memoizedValue: t,
				next: null
			}, za === null) {
				if (Ra === null) throw Error(a(308));
				za = e, Ra.dependencies = {
					lanes: 0,
					firstContext: e
				};
			} else za = za.next = e;
		}
		return t;
	}
	var Ka = null;
	function qa(e) {
		Ka === null ? Ka = [e] : Ka.push(e);
	}
	function Ja(e, t, n, r) {
		var i = t.interleaved;
		return i === null ? (n.next = n, qa(t)) : (n.next = i.next, i.next = n), t.interleaved = n, Ya(e, r);
	}
	function Ya(e, t) {
		e.lanes |= t;
		var n = e.alternate;
		for (n !== null && (n.lanes |= t), n = e, e = e.return; e !== null;) e.childLanes |= t, n = e.alternate, n !== null && (n.childLanes |= t), n = e, e = e.return;
		return n.tag === 3 ? n.stateNode : null;
	}
	var Xa = !1;
	function Za(e) {
		e.updateQueue = {
			baseState: e.memoizedState,
			firstBaseUpdate: null,
			lastBaseUpdate: null,
			shared: {
				pending: null,
				interleaved: null,
				lanes: 0
			},
			effects: null
		};
	}
	function Qa(e, t) {
		e = e.updateQueue, t.updateQueue === e && (t.updateQueue = {
			baseState: e.baseState,
			firstBaseUpdate: e.firstBaseUpdate,
			lastBaseUpdate: e.lastBaseUpdate,
			shared: e.shared,
			effects: e.effects
		});
	}
	function $a(e, t) {
		return {
			eventTime: e,
			lane: t,
			tag: 0,
			payload: null,
			callback: null,
			next: null
		};
	}
	function eo(e, t, n) {
		var r = e.updateQueue;
		if (r === null) return null;
		if (r = r.shared, $ & 2) {
			var i = r.pending;
			return i === null ? t.next = t : (t.next = i.next, i.next = t), r.pending = t, Ya(e, n);
		}
		return i = r.interleaved, i === null ? (t.next = t, qa(r)) : (t.next = i.next, i.next = t), r.interleaved = t, Ya(e, n);
	}
	function to(e, t, n) {
		if (t = t.updateQueue, t !== null && (t = t.shared, n & 4194240)) {
			var r = t.lanes;
			r &= e.pendingLanes, n |= r, t.lanes = n, Ht(e, n);
		}
	}
	function no(e, t) {
		var n = e.updateQueue, r = e.alternate;
		if (r !== null && (r = r.updateQueue, n === r)) {
			var i = null, a = null;
			if (n = n.firstBaseUpdate, n !== null) {
				do {
					var o = {
						eventTime: n.eventTime,
						lane: n.lane,
						tag: n.tag,
						payload: n.payload,
						callback: n.callback,
						next: null
					};
					a === null ? i = a = o : a = a.next = o, n = n.next;
				} while (n !== null);
				a === null ? i = a = t : a = a.next = t;
			} else i = a = t;
			n = {
				baseState: r.baseState,
				firstBaseUpdate: i,
				lastBaseUpdate: a,
				shared: r.shared,
				effects: r.effects
			}, e.updateQueue = n;
			return;
		}
		e = n.lastBaseUpdate, e === null ? n.firstBaseUpdate = t : e.next = t, n.lastBaseUpdate = t;
	}
	function ro(e, t, n, r) {
		var i = e.updateQueue;
		Xa = !1;
		var a = i.firstBaseUpdate, o = i.lastBaseUpdate, s = i.shared.pending;
		if (s !== null) {
			i.shared.pending = null;
			var c = s, l = c.next;
			c.next = null, o === null ? a = l : o.next = l, o = c;
			var u = e.alternate;
			u !== null && (u = u.updateQueue, s = u.lastBaseUpdate, s !== o && (s === null ? u.firstBaseUpdate = l : s.next = l, u.lastBaseUpdate = c));
		}
		if (a !== null) {
			var d = i.baseState;
			o = 0, u = l = c = null, s = a;
			do {
				var f = s.lane, p = s.eventTime;
				if ((r & f) === f) {
					u !== null && (u = u.next = {
						eventTime: p,
						lane: 0,
						tag: s.tag,
						payload: s.payload,
						callback: s.callback,
						next: null
					});
					a: {
						var m = e, h = s;
						switch (f = t, p = n, h.tag) {
							case 1:
								if (m = h.payload, typeof m == "function") {
									d = m.call(p, d, f);
									break a;
								}
								d = m;
								break a;
							case 3: m.flags = m.flags & -65537 | 128;
							case 0:
								if (m = h.payload, f = typeof m == "function" ? m.call(p, d, f) : m, f == null) break a;
								d = P({}, d, f);
								break a;
							case 2: Xa = !0;
						}
					}
					s.callback !== null && s.lane !== 0 && (e.flags |= 64, f = i.effects, f === null ? i.effects = [s] : f.push(s));
				} else p = {
					eventTime: p,
					lane: f,
					tag: s.tag,
					payload: s.payload,
					callback: s.callback,
					next: null
				}, u === null ? (l = u = p, c = d) : u = u.next = p, o |= f;
				if (s = s.next, s === null) {
					if (s = i.shared.pending, s === null) break;
					f = s, s = f.next, f.next = null, i.lastBaseUpdate = f, i.shared.pending = null;
				}
			} while (1);
			if (u === null && (c = d), i.baseState = c, i.firstBaseUpdate = l, i.lastBaseUpdate = u, t = i.shared.interleaved, t !== null) {
				i = t;
				do
					o |= i.lane, i = i.next;
				while (i !== t);
			} else a === null && (i.shared.lanes = 0);
			Jc |= o, e.lanes = o, e.memoizedState = d;
		}
	}
	function io(e, t, n) {
		if (e = t.effects, t.effects = null, e !== null) for (t = 0; t < e.length; t++) {
			var r = e[t], i = r.callback;
			if (i !== null) {
				if (r.callback = null, r = n, typeof i != "function") throw Error(a(191, i));
				i.call(r);
			}
		}
	}
	var ao = {}, oo = Hi(ao), so = Hi(ao), co = Hi(ao);
	function lo(e) {
		if (e === ao) throw Error(a(174));
		return e;
	}
	function uo(e, t) {
		switch (q(co, t), q(so, e), q(oo, ao), e = t.nodeType, e) {
			case 9:
			case 11:
				t = (t = t.documentElement) ? t.namespaceURI : Oe(null, "");
				break;
			default: e = e === 8 ? t.parentNode : t, t = e.namespaceURI || null, e = e.tagName, t = Oe(t, e);
		}
		K(oo), q(oo, t);
	}
	function fo() {
		K(oo), K(so), K(co);
	}
	function po(e) {
		lo(co.current);
		var t = lo(oo.current), n = Oe(t, e.type);
		t !== n && (q(so, e), q(oo, n));
	}
	function mo(e) {
		so.current === e && (K(oo), K(so));
	}
	var X = Hi(0);
	function ho(e) {
		for (var t = e; t !== null;) {
			if (t.tag === 13) {
				var n = t.memoizedState;
				if (n !== null && (n = n.dehydrated, n === null || n.data === "$?" || n.data === "$!")) return t;
			} else if (t.tag === 19 && t.memoizedProps.revealOrder !== void 0) {
				if (t.flags & 128) return t;
			} else if (t.child !== null) {
				t.child.return = t, t = t.child;
				continue;
			}
			if (t === e) break;
			for (; t.sibling === null;) {
				if (t.return === null || t.return === e) return null;
				t = t.return;
			}
			t.sibling.return = t.return, t = t.sibling;
		}
		return null;
	}
	var go = [];
	function _o() {
		for (var e = 0; e < go.length; e++) go[e]._workInProgressVersionPrimary = null;
		go.length = 0;
	}
	var vo = C.ReactCurrentDispatcher, yo = C.ReactCurrentBatchConfig, bo = 0, Z = null, xo = null, So = null, Co = !1, wo = !1, To = 0, Eo = 0;
	function Do() {
		throw Error(a(321));
	}
	function Oo(e, t) {
		if (t === null) return !1;
		for (var n = 0; n < t.length && n < e.length; n++) if (!Or(e[n], t[n])) return !1;
		return !0;
	}
	function ko(e, t, n, r, i, o) {
		if (bo = o, Z = t, t.memoizedState = null, t.updateQueue = null, t.lanes = 0, vo.current = e === null || e.memoizedState === null ? fs : ps, e = n(r, i), wo) {
			o = 0;
			do {
				if (wo = !1, To = 0, 25 <= o) throw Error(a(301));
				o += 1, So = xo = null, t.updateQueue = null, vo.current = ms, e = n(r, i);
			} while (wo);
		}
		if (vo.current = ds, t = xo !== null && xo.next !== null, bo = 0, So = xo = Z = null, Co = !1, t) throw Error(a(300));
		return e;
	}
	function Ao() {
		var e = To !== 0;
		return To = 0, e;
	}
	function jo() {
		var e = {
			memoizedState: null,
			baseState: null,
			baseQueue: null,
			queue: null,
			next: null
		};
		return So === null ? Z.memoizedState = So = e : So = So.next = e, So;
	}
	function Mo() {
		if (xo === null) {
			var e = Z.alternate;
			e = e === null ? null : e.memoizedState;
		} else e = xo.next;
		var t = So === null ? Z.memoizedState : So.next;
		if (t !== null) So = t, xo = e;
		else {
			if (e === null) throw Error(a(310));
			xo = e, e = {
				memoizedState: xo.memoizedState,
				baseState: xo.baseState,
				baseQueue: xo.baseQueue,
				queue: xo.queue,
				next: null
			}, So === null ? Z.memoizedState = So = e : So = So.next = e;
		}
		return So;
	}
	function No(e, t) {
		return typeof t == "function" ? t(e) : t;
	}
	function Po(e) {
		var t = Mo(), n = t.queue;
		if (n === null) throw Error(a(311));
		n.lastRenderedReducer = e;
		var r = xo, i = r.baseQueue, o = n.pending;
		if (o !== null) {
			if (i !== null) {
				var s = i.next;
				i.next = o.next, o.next = s;
			}
			r.baseQueue = i = o, n.pending = null;
		}
		if (i !== null) {
			o = i.next, r = r.baseState;
			var c = s = null, l = null, u = o;
			do {
				var d = u.lane;
				if ((bo & d) === d) l !== null && (l = l.next = {
					lane: 0,
					action: u.action,
					hasEagerState: u.hasEagerState,
					eagerState: u.eagerState,
					next: null
				}), r = u.hasEagerState ? u.eagerState : e(r, u.action);
				else {
					var f = {
						lane: d,
						action: u.action,
						hasEagerState: u.hasEagerState,
						eagerState: u.eagerState,
						next: null
					};
					l === null ? (c = l = f, s = r) : l = l.next = f, Z.lanes |= d, Jc |= d;
				}
				u = u.next;
			} while (u !== null && u !== o);
			l === null ? s = r : l.next = c, Or(r, t.memoizedState) || (Ms = !0), t.memoizedState = r, t.baseState = s, t.baseQueue = l, n.lastRenderedState = r;
		}
		if (e = n.interleaved, e !== null) {
			i = e;
			do
				o = i.lane, Z.lanes |= o, Jc |= o, i = i.next;
			while (i !== e);
		} else i === null && (n.lanes = 0);
		return [t.memoizedState, n.dispatch];
	}
	function Fo(e) {
		var t = Mo(), n = t.queue;
		if (n === null) throw Error(a(311));
		n.lastRenderedReducer = e;
		var r = n.dispatch, i = n.pending, o = t.memoizedState;
		if (i !== null) {
			n.pending = null;
			var s = i = i.next;
			do
				o = e(o, s.action), s = s.next;
			while (s !== i);
			Or(o, t.memoizedState) || (Ms = !0), t.memoizedState = o, t.baseQueue === null && (t.baseState = o), n.lastRenderedState = o;
		}
		return [o, r];
	}
	function Io() {}
	function Lo(e, t) {
		var n = Z, r = Mo(), i = t(), o = !Or(r.memoizedState, i);
		if (o && (r.memoizedState = i, Ms = !0), r = r.queue, Yo(Bo.bind(null, n, r, e), [e]), r.getSnapshot !== t || o || So !== null && So.memoizedState.tag & 1) {
			if (n.flags |= 2048, Wo(9, zo.bind(null, n, r, i, t), void 0, null), Vc === null) throw Error(a(349));
			bo & 30 || Ro(n, t, i);
		}
		return i;
	}
	function Ro(e, t, n) {
		e.flags |= 16384, e = {
			getSnapshot: t,
			value: n
		}, t = Z.updateQueue, t === null ? (t = {
			lastEffect: null,
			stores: null
		}, Z.updateQueue = t, t.stores = [e]) : (n = t.stores, n === null ? t.stores = [e] : n.push(e));
	}
	function zo(e, t, n, r) {
		t.value = n, t.getSnapshot = r, Vo(t) && Ho(e);
	}
	function Bo(e, t, n) {
		return n(function() {
			Vo(t) && Ho(e);
		});
	}
	function Vo(e) {
		var t = e.getSnapshot;
		e = e.value;
		try {
			var n = t();
			return !Or(e, n);
		} catch {
			return !0;
		}
	}
	function Ho(e) {
		var t = Ya(e, 1);
		t !== null && ml(t, e, 1, -1);
	}
	function Uo(e) {
		var t = jo();
		return typeof e == "function" && (e = e()), t.memoizedState = t.baseState = e, e = {
			pending: null,
			interleaved: null,
			lanes: 0,
			dispatch: null,
			lastRenderedReducer: No,
			lastRenderedState: e
		}, t.queue = e, e = e.dispatch = ss.bind(null, Z, e), [t.memoizedState, e];
	}
	function Wo(e, t, n, r) {
		return e = {
			tag: e,
			create: t,
			destroy: n,
			deps: r,
			next: null
		}, t = Z.updateQueue, t === null ? (t = {
			lastEffect: null,
			stores: null
		}, Z.updateQueue = t, t.lastEffect = e.next = e) : (n = t.lastEffect, n === null ? t.lastEffect = e.next = e : (r = n.next, n.next = e, e.next = r, t.lastEffect = e)), e;
	}
	function Go() {
		return Mo().memoizedState;
	}
	function Ko(e, t, n, r) {
		var i = jo();
		Z.flags |= e, i.memoizedState = Wo(1 | t, n, void 0, r === void 0 ? null : r);
	}
	function qo(e, t, n, r) {
		var i = Mo();
		r = r === void 0 ? null : r;
		var a = void 0;
		if (xo !== null) {
			var o = xo.memoizedState;
			if (a = o.destroy, r !== null && Oo(r, o.deps)) {
				i.memoizedState = Wo(t, n, a, r);
				return;
			}
		}
		Z.flags |= e, i.memoizedState = Wo(1 | t, n, a, r);
	}
	function Jo(e, t) {
		return Ko(8390656, 8, e, t);
	}
	function Yo(e, t) {
		return qo(2048, 8, e, t);
	}
	function Xo(e, t) {
		return qo(4, 2, e, t);
	}
	function Zo(e, t) {
		return qo(4, 4, e, t);
	}
	function Qo(e, t) {
		if (typeof t == "function") return e = e(), t(e), function() {
			t(null);
		};
		if (t != null) return e = e(), t.current = e, function() {
			t.current = null;
		};
	}
	function $o(e, t, n) {
		return n = n == null ? null : n.concat([e]), qo(4, 4, Qo.bind(null, t, e), n);
	}
	function es() {}
	function ts(e, t) {
		var n = Mo();
		t = t === void 0 ? null : t;
		var r = n.memoizedState;
		return r !== null && t !== null && Oo(t, r[1]) ? r[0] : (n.memoizedState = [e, t], e);
	}
	function ns(e, t) {
		var n = Mo();
		t = t === void 0 ? null : t;
		var r = n.memoizedState;
		return r !== null && t !== null && Oo(t, r[1]) ? r[0] : (e = e(), n.memoizedState = [e, t], e);
	}
	function rs(e, t, n) {
		return bo & 21 ? (Or(n, t) || (n = Rt(), Z.lanes |= n, Jc |= n, e.baseState = !0), t) : (e.baseState && (e.baseState = !1, Ms = !0), e.memoizedState = n);
	}
	function is(e, t) {
		var n = z;
		z = n !== 0 && 4 > n ? n : 4, e(!0);
		var r = yo.transition;
		yo.transition = {};
		try {
			e(!1), t();
		} finally {
			z = n, yo.transition = r;
		}
	}
	function as() {
		return Mo().memoizedState;
	}
	function os(e, t, n) {
		var r = pl(e);
		if (n = {
			lane: r,
			action: n,
			hasEagerState: !1,
			eagerState: null,
			next: null
		}, cs(e)) ls(t, n);
		else if (n = Ja(e, t, n, r), n !== null) {
			var i = fl();
			ml(n, e, r, i), us(n, t, r);
		}
	}
	function ss(e, t, n) {
		var r = pl(e), i = {
			lane: r,
			action: n,
			hasEagerState: !1,
			eagerState: null,
			next: null
		};
		if (cs(e)) ls(t, i);
		else {
			var a = e.alternate;
			if (e.lanes === 0 && (a === null || a.lanes === 0) && (a = t.lastRenderedReducer, a !== null)) try {
				var o = t.lastRenderedState, s = a(o, n);
				if (i.hasEagerState = !0, i.eagerState = s, Or(s, o)) {
					var c = t.interleaved;
					c === null ? (i.next = i, qa(t)) : (i.next = c.next, c.next = i), t.interleaved = i;
					return;
				}
			} catch {}
			n = Ja(e, t, i, r), n !== null && (i = fl(), ml(n, e, r, i), us(n, t, r));
		}
	}
	function cs(e) {
		var t = e.alternate;
		return e === Z || t !== null && t === Z;
	}
	function ls(e, t) {
		wo = Co = !0;
		var n = e.pending;
		n === null ? t.next = t : (t.next = n.next, n.next = t), e.pending = t;
	}
	function us(e, t, n) {
		if (n & 4194240) {
			var r = t.lanes;
			r &= e.pendingLanes, n |= r, t.lanes = n, Ht(e, n);
		}
	}
	var ds = {
		readContext: Ga,
		useCallback: Do,
		useContext: Do,
		useEffect: Do,
		useImperativeHandle: Do,
		useInsertionEffect: Do,
		useLayoutEffect: Do,
		useMemo: Do,
		useReducer: Do,
		useRef: Do,
		useState: Do,
		useDebugValue: Do,
		useDeferredValue: Do,
		useTransition: Do,
		useMutableSource: Do,
		useSyncExternalStore: Do,
		useId: Do,
		unstable_isNewReconciler: !1
	}, fs = {
		readContext: Ga,
		useCallback: function(e, t) {
			return jo().memoizedState = [e, t === void 0 ? null : t], e;
		},
		useContext: Ga,
		useEffect: Jo,
		useImperativeHandle: function(e, t, n) {
			return n = n == null ? null : n.concat([e]), Ko(4194308, 4, Qo.bind(null, t, e), n);
		},
		useLayoutEffect: function(e, t) {
			return Ko(4194308, 4, e, t);
		},
		useInsertionEffect: function(e, t) {
			return Ko(4, 2, e, t);
		},
		useMemo: function(e, t) {
			var n = jo();
			return t = t === void 0 ? null : t, e = e(), n.memoizedState = [e, t], e;
		},
		useReducer: function(e, t, n) {
			var r = jo();
			return t = n === void 0 ? t : n(t), r.memoizedState = r.baseState = t, e = {
				pending: null,
				interleaved: null,
				lanes: 0,
				dispatch: null,
				lastRenderedReducer: e,
				lastRenderedState: t
			}, r.queue = e, e = e.dispatch = os.bind(null, Z, e), [r.memoizedState, e];
		},
		useRef: function(e) {
			var t = jo();
			return e = { current: e }, t.memoizedState = e;
		},
		useState: Uo,
		useDebugValue: es,
		useDeferredValue: function(e) {
			return jo().memoizedState = e;
		},
		useTransition: function() {
			var e = Uo(!1), t = e[0];
			return e = is.bind(null, e[1]), jo().memoizedState = e, [t, e];
		},
		useMutableSource: function() {},
		useSyncExternalStore: function(e, t, n) {
			var r = Z, i = jo();
			if (Y) {
				if (n === void 0) throw Error(a(407));
				n = n();
			} else {
				if (n = t(), Vc === null) throw Error(a(349));
				bo & 30 || Ro(r, t, n);
			}
			i.memoizedState = n;
			var o = {
				value: n,
				getSnapshot: t
			};
			return i.queue = o, Jo(Bo.bind(null, r, o, e), [e]), r.flags |= 2048, Wo(9, zo.bind(null, r, o, n, t), void 0, null), n;
		},
		useId: function() {
			var e = jo(), t = Vc.identifierPrefix;
			if (Y) {
				var n = pa, r = fa;
				n = (r & ~(1 << 32 - Dt(r) - 1)).toString(32) + n, t = ":" + t + "R" + n, n = To++, 0 < n && (t += "H" + n.toString(32)), t += ":";
			} else n = Eo++, t = ":" + t + "r" + n.toString(32) + ":";
			return e.memoizedState = t;
		},
		unstable_isNewReconciler: !1
	}, ps = {
		readContext: Ga,
		useCallback: ts,
		useContext: Ga,
		useEffect: Yo,
		useImperativeHandle: $o,
		useInsertionEffect: Xo,
		useLayoutEffect: Zo,
		useMemo: ns,
		useReducer: Po,
		useRef: Go,
		useState: function() {
			return Po(No);
		},
		useDebugValue: es,
		useDeferredValue: function(e) {
			return rs(Mo(), xo.memoizedState, e);
		},
		useTransition: function() {
			return [Po(No)[0], Mo().memoizedState];
		},
		useMutableSource: Io,
		useSyncExternalStore: Lo,
		useId: as,
		unstable_isNewReconciler: !1
	}, ms = {
		readContext: Ga,
		useCallback: ts,
		useContext: Ga,
		useEffect: Yo,
		useImperativeHandle: $o,
		useInsertionEffect: Xo,
		useLayoutEffect: Zo,
		useMemo: ns,
		useReducer: Fo,
		useRef: Go,
		useState: function() {
			return Fo(No);
		},
		useDebugValue: es,
		useDeferredValue: function(e) {
			var t = Mo();
			return xo === null ? t.memoizedState = e : rs(t, xo.memoizedState, e);
		},
		useTransition: function() {
			return [Fo(No)[0], Mo().memoizedState];
		},
		useMutableSource: Io,
		useSyncExternalStore: Lo,
		useId: as,
		unstable_isNewReconciler: !1
	};
	function hs(e, t) {
		if (e && e.defaultProps) {
			for (var n in t = P({}, t), e = e.defaultProps, e) t[n] === void 0 && (t[n] = e[n]);
			return t;
		}
		return t;
	}
	function gs(e, t, n, r) {
		t = e.memoizedState, n = n(r, t), n = n == null ? t : P({}, t, n), e.memoizedState = n, e.lanes === 0 && (e.updateQueue.baseState = n);
	}
	var _s = {
		isMounted: function(e) {
			return (e = e._reactInternals) ? R(e) === e : !1;
		},
		enqueueSetState: function(e, t, n) {
			e = e._reactInternals;
			var r = fl(), i = pl(e), a = $a(r, i);
			a.payload = t, n != null && (a.callback = n), t = eo(e, a, i), t !== null && (ml(t, e, i, r), to(t, e, i));
		},
		enqueueReplaceState: function(e, t, n) {
			e = e._reactInternals;
			var r = fl(), i = pl(e), a = $a(r, i);
			a.tag = 1, a.payload = t, n != null && (a.callback = n), t = eo(e, a, i), t !== null && (ml(t, e, i, r), to(t, e, i));
		},
		enqueueForceUpdate: function(e, t) {
			e = e._reactInternals;
			var n = fl(), r = pl(e), i = $a(n, r);
			i.tag = 2, t != null && (i.callback = t), t = eo(e, i, r), t !== null && (ml(t, e, r, n), to(t, e, r));
		}
	};
	function vs(e, t, n, r, i, a, o) {
		return e = e.stateNode, typeof e.shouldComponentUpdate == "function" ? e.shouldComponentUpdate(r, a, o) : t.prototype && t.prototype.isPureReactComponent ? !kr(n, r) || !kr(i, a) : !0;
	}
	function ys(e, t, n) {
		var r = !1, i = Ui, a = t.contextType;
		return typeof a == "object" && a ? a = Ga(a) : (i = qi(t) ? Gi : Wi.current, r = t.contextTypes, a = (r = r != null) ? Ki(e, i) : Ui), t = new t(n, a), e.memoizedState = t.state !== null && t.state !== void 0 ? t.state : null, t.updater = _s, e.stateNode = t, t._reactInternals = e, r && (e = e.stateNode, e.__reactInternalMemoizedUnmaskedChildContext = i, e.__reactInternalMemoizedMaskedChildContext = a), t;
	}
	function bs(e, t, n, r) {
		e = t.state, typeof t.componentWillReceiveProps == "function" && t.componentWillReceiveProps(n, r), typeof t.UNSAFE_componentWillReceiveProps == "function" && t.UNSAFE_componentWillReceiveProps(n, r), t.state !== e && _s.enqueueReplaceState(t, t.state, null);
	}
	function xs(e, t, n, r) {
		var i = e.stateNode;
		i.props = n, i.state = e.memoizedState, i.refs = {}, Za(e);
		var a = t.contextType;
		typeof a == "object" && a ? i.context = Ga(a) : (a = qi(t) ? Gi : Wi.current, i.context = Ki(e, a)), i.state = e.memoizedState, a = t.getDerivedStateFromProps, typeof a == "function" && (gs(e, t, a, n), i.state = e.memoizedState), typeof t.getDerivedStateFromProps == "function" || typeof i.getSnapshotBeforeUpdate == "function" || typeof i.UNSAFE_componentWillMount != "function" && typeof i.componentWillMount != "function" || (t = i.state, typeof i.componentWillMount == "function" && i.componentWillMount(), typeof i.UNSAFE_componentWillMount == "function" && i.UNSAFE_componentWillMount(), t !== i.state && _s.enqueueReplaceState(i, i.state, null), ro(e, n, i, r), i.state = e.memoizedState), typeof i.componentDidMount == "function" && (e.flags |= 4194308);
	}
	function Ss(e, t) {
		try {
			var n = "", r = t;
			do
				n += le(r), r = r.return;
			while (r);
			var i = n;
		} catch (e) {
			i = "\nError generating stack: " + e.message + "\n" + e.stack;
		}
		return {
			value: e,
			source: t,
			stack: i,
			digest: null
		};
	}
	function Cs(e, t, n) {
		return {
			value: e,
			source: null,
			stack: n ?? null,
			digest: t ?? null
		};
	}
	function ws(e, t) {
		try {
			console.error(t.value);
		} catch (e) {
			setTimeout(function() {
				throw e;
			});
		}
	}
	var Ts = typeof WeakMap == "function" ? WeakMap : Map;
	function Es(e, t, n) {
		n = $a(-1, n), n.tag = 3, n.payload = { element: null };
		var r = t.value;
		return n.callback = function() {
			nl || (nl = !0, rl = r), ws(e, t);
		}, n;
	}
	function Ds(e, t, n) {
		n = $a(-1, n), n.tag = 3;
		var r = e.type.getDerivedStateFromError;
		if (typeof r == "function") {
			var i = t.value;
			n.payload = function() {
				return r(i);
			}, n.callback = function() {
				ws(e, t);
			};
		}
		var a = e.stateNode;
		return a !== null && typeof a.componentDidCatch == "function" && (n.callback = function() {
			ws(e, t), typeof r != "function" && (il === null ? il = /* @__PURE__ */ new Set([this]) : il.add(this));
			var n = t.stack;
			this.componentDidCatch(t.value, { componentStack: n === null ? "" : n });
		}), n;
	}
	function Os(e, t, n) {
		var r = e.pingCache;
		if (r === null) {
			r = e.pingCache = new Ts();
			var i = /* @__PURE__ */ new Set();
			r.set(t, i);
		} else i = r.get(t), i === void 0 && (i = /* @__PURE__ */ new Set(), r.set(t, i));
		i.has(n) || (i.add(n), e = zl.bind(null, e, t, n), t.then(e, e));
	}
	function ks(e) {
		do {
			var t;
			if ((t = e.tag === 13) && (t = e.memoizedState, t = t === null || t.dehydrated !== null), t) return e;
			e = e.return;
		} while (e !== null);
		return null;
	}
	function As(e, t, n, r, i) {
		return e.mode & 1 ? (e.flags |= 65536, e.lanes = i, e) : (e === t ? e.flags |= 65536 : (e.flags |= 128, n.flags |= 131072, n.flags &= -52805, n.tag === 1 && (n.alternate === null ? n.tag = 17 : (t = $a(-1, 1), t.tag = 2, eo(n, t, 1))), n.lanes |= 1), e);
	}
	var js = C.ReactCurrentOwner, Ms = !1;
	function Ns(e, t, n, r) {
		t.child = e === null ? Ia(t, null, n, r) : Fa(t, e.child, n, r);
	}
	function Ps(e, t, n, r, i) {
		n = n.render;
		var a = t.ref;
		return Wa(t, i), r = ko(e, t, n, r, a, i), n = Ao(), e !== null && !Ms ? (t.updateQueue = e.updateQueue, t.flags &= -2053, e.lanes &= ~i, ec(e, t, i)) : (Y && n && ga(t), t.flags |= 1, Ns(e, t, r, i), t.child);
	}
	function Fs(e, t, n, r, i) {
		if (e === null) {
			var a = n.type;
			return typeof a == "function" && !ql(a) && a.defaultProps === void 0 && n.compare === null && n.defaultProps === void 0 ? (t.tag = 15, t.type = a, Is(e, t, a, r, i)) : (e = Xl(n.type, null, r, t, t.mode, i), e.ref = t.ref, e.return = t, t.child = e);
		}
		if (a = e.child, (e.lanes & i) === 0) {
			var o = a.memoizedProps;
			if (n = n.compare, n = n === null ? kr : n, n(o, r) && e.ref === t.ref) return ec(e, t, i);
		}
		return t.flags |= 1, e = Yl(a, r), e.ref = t.ref, e.return = t, t.child = e;
	}
	function Is(e, t, n, r, i) {
		if (e !== null) {
			var a = e.memoizedProps;
			if (kr(a, r) && e.ref === t.ref) {
				if (Ms = !1, t.pendingProps = r = a, (e.lanes & i) !== 0) e.flags & 131072 && (Ms = !0);
				else return t.lanes = e.lanes, ec(e, t, i);
			}
		}
		return zs(e, t, n, r, i);
	}
	function Ls(e, t, n) {
		var r = t.pendingProps, i = r.children, a = e === null ? null : e.memoizedState;
		if (r.mode === "hidden") {
			if (!(t.mode & 1)) t.memoizedState = {
				baseLanes: 0,
				cachePool: null,
				transitions: null
			}, q(Gc, Wc), Wc |= n;
			else {
				if (!(n & 1073741824)) return e = a === null ? n : a.baseLanes | n, t.lanes = t.childLanes = 1073741824, t.memoizedState = {
					baseLanes: e,
					cachePool: null,
					transitions: null
				}, t.updateQueue = null, q(Gc, Wc), Wc |= e, null;
				t.memoizedState = {
					baseLanes: 0,
					cachePool: null,
					transitions: null
				}, r = a === null ? n : a.baseLanes, q(Gc, Wc), Wc |= r;
			}
		} else a === null ? r = n : (r = a.baseLanes | n, t.memoizedState = null), q(Gc, Wc), Wc |= r;
		return Ns(e, t, i, n), t.child;
	}
	function Rs(e, t) {
		var n = t.ref;
		(e === null && n !== null || e !== null && e.ref !== n) && (t.flags |= 512, t.flags |= 2097152);
	}
	function zs(e, t, n, r, i) {
		var a = qi(n) ? Gi : Wi.current;
		return a = Ki(t, a), Wa(t, i), n = ko(e, t, n, r, a, i), r = Ao(), e !== null && !Ms ? (t.updateQueue = e.updateQueue, t.flags &= -2053, e.lanes &= ~i, ec(e, t, i)) : (Y && r && ga(t), t.flags |= 1, Ns(e, t, n, i), t.child);
	}
	function Bs(e, t, n, r, i) {
		if (qi(n)) {
			var a = !0;
			Zi(t);
		} else a = !1;
		if (Wa(t, i), t.stateNode === null) $s(e, t), ys(t, n, r), xs(t, n, r, i), r = !0;
		else if (e === null) {
			var o = t.stateNode, s = t.memoizedProps;
			o.props = s;
			var c = o.context, l = n.contextType;
			typeof l == "object" && l ? l = Ga(l) : (l = qi(n) ? Gi : Wi.current, l = Ki(t, l));
			var u = n.getDerivedStateFromProps, d = typeof u == "function" || typeof o.getSnapshotBeforeUpdate == "function";
			d || typeof o.UNSAFE_componentWillReceiveProps != "function" && typeof o.componentWillReceiveProps != "function" || (s !== r || c !== l) && bs(t, o, r, l), Xa = !1;
			var f = t.memoizedState;
			o.state = f, ro(t, r, o, i), c = t.memoizedState, s !== r || f !== c || J.current || Xa ? (typeof u == "function" && (gs(t, n, u, r), c = t.memoizedState), (s = Xa || vs(t, n, s, r, f, c, l)) ? (d || typeof o.UNSAFE_componentWillMount != "function" && typeof o.componentWillMount != "function" || (typeof o.componentWillMount == "function" && o.componentWillMount(), typeof o.UNSAFE_componentWillMount == "function" && o.UNSAFE_componentWillMount()), typeof o.componentDidMount == "function" && (t.flags |= 4194308)) : (typeof o.componentDidMount == "function" && (t.flags |= 4194308), t.memoizedProps = r, t.memoizedState = c), o.props = r, o.state = c, o.context = l, r = s) : (typeof o.componentDidMount == "function" && (t.flags |= 4194308), r = !1);
		} else {
			o = t.stateNode, Qa(e, t), s = t.memoizedProps, l = t.type === t.elementType ? s : hs(t.type, s), o.props = l, d = t.pendingProps, f = o.context, c = n.contextType, typeof c == "object" && c ? c = Ga(c) : (c = qi(n) ? Gi : Wi.current, c = Ki(t, c));
			var p = n.getDerivedStateFromProps;
			(u = typeof p == "function" || typeof o.getSnapshotBeforeUpdate == "function") || typeof o.UNSAFE_componentWillReceiveProps != "function" && typeof o.componentWillReceiveProps != "function" || (s !== d || f !== c) && bs(t, o, r, c), Xa = !1, f = t.memoizedState, o.state = f, ro(t, r, o, i);
			var m = t.memoizedState;
			s !== d || f !== m || J.current || Xa ? (typeof p == "function" && (gs(t, n, p, r), m = t.memoizedState), (l = Xa || vs(t, n, l, r, f, m, c) || !1) ? (u || typeof o.UNSAFE_componentWillUpdate != "function" && typeof o.componentWillUpdate != "function" || (typeof o.componentWillUpdate == "function" && o.componentWillUpdate(r, m, c), typeof o.UNSAFE_componentWillUpdate == "function" && o.UNSAFE_componentWillUpdate(r, m, c)), typeof o.componentDidUpdate == "function" && (t.flags |= 4), typeof o.getSnapshotBeforeUpdate == "function" && (t.flags |= 1024)) : (typeof o.componentDidUpdate != "function" || s === e.memoizedProps && f === e.memoizedState || (t.flags |= 4), typeof o.getSnapshotBeforeUpdate != "function" || s === e.memoizedProps && f === e.memoizedState || (t.flags |= 1024), t.memoizedProps = r, t.memoizedState = m), o.props = r, o.state = m, o.context = c, r = l) : (typeof o.componentDidUpdate != "function" || s === e.memoizedProps && f === e.memoizedState || (t.flags |= 4), typeof o.getSnapshotBeforeUpdate != "function" || s === e.memoizedProps && f === e.memoizedState || (t.flags |= 1024), r = !1);
		}
		return Vs(e, t, n, r, a, i);
	}
	function Vs(e, t, n, r, i, a) {
		Rs(e, t);
		var o = !!(t.flags & 128);
		if (!r && !o) return i && Qi(t, n, !1), ec(e, t, a);
		r = t.stateNode, js.current = t;
		var s = o && typeof n.getDerivedStateFromError != "function" ? null : r.render();
		return t.flags |= 1, e !== null && o ? (t.child = Fa(t, e.child, null, a), t.child = Fa(t, null, s, a)) : Ns(e, t, s, a), t.memoizedState = r.state, i && Qi(t, n, !0), t.child;
	}
	function Hs(e) {
		var t = e.stateNode;
		t.pendingContext ? Yi(e, t.pendingContext, t.pendingContext !== t.context) : t.context && Yi(e, t.context, !1), uo(e, t.containerInfo);
	}
	function Us(e, t, n, r, i) {
		return Oa(), ka(i), t.flags |= 256, Ns(e, t, n, r), t.child;
	}
	var Ws = {
		dehydrated: null,
		treeContext: null,
		retryLane: 0
	};
	function Gs(e) {
		return {
			baseLanes: e,
			cachePool: null,
			transitions: null
		};
	}
	function Ks(e, t, n) {
		var r = t.pendingProps, i = X.current, a = !1, o = !!(t.flags & 128), s;
		if ((s = o) || (s = e !== null && e.memoizedState === null ? !1 : !!(i & 2)), s ? (a = !0, t.flags &= -129) : (e === null || e.memoizedState !== null) && (i |= 1), q(X, i & 1), e === null) return wa(t), e = t.memoizedState, e !== null && (e = e.dehydrated, e !== null) ? (t.lanes = t.mode & 1 ? e.data === "$!" ? 8 : 1073741824 : 1, null) : (o = r.children, e = r.fallback, a ? (r = t.mode, a = t.child, o = {
			mode: "hidden",
			children: o
		}, !(r & 1) && a !== null ? (a.childLanes = 0, a.pendingProps = o) : a = Ql(o, r, 0, null), e = Zl(e, r, n, null), a.return = t, e.return = t, a.sibling = e, t.child = a, t.child.memoizedState = Gs(n), t.memoizedState = Ws, e) : qs(t, o));
		if (i = e.memoizedState, i !== null && (s = i.dehydrated, s !== null)) return Ys(e, t, o, r, s, i, n);
		if (a) {
			a = r.fallback, o = t.mode, i = e.child, s = i.sibling;
			var c = {
				mode: "hidden",
				children: r.children
			};
			return !(o & 1) && t.child !== i ? (r = t.child, r.childLanes = 0, r.pendingProps = c, t.deletions = null) : (r = Yl(i, c), r.subtreeFlags = i.subtreeFlags & 14680064), s === null ? (a = Zl(a, o, n, null), a.flags |= 2) : a = Yl(s, a), a.return = t, r.return = t, r.sibling = a, t.child = r, r = a, a = t.child, o = e.child.memoizedState, o = o === null ? Gs(n) : {
				baseLanes: o.baseLanes | n,
				cachePool: null,
				transitions: o.transitions
			}, a.memoizedState = o, a.childLanes = e.childLanes & ~n, t.memoizedState = Ws, r;
		}
		return a = e.child, e = a.sibling, r = Yl(a, {
			mode: "visible",
			children: r.children
		}), !(t.mode & 1) && (r.lanes = n), r.return = t, r.sibling = null, e !== null && (n = t.deletions, n === null ? (t.deletions = [e], t.flags |= 16) : n.push(e)), t.child = r, t.memoizedState = null, r;
	}
	function qs(e, t) {
		return t = Ql({
			mode: "visible",
			children: t
		}, e.mode, 0, null), t.return = e, e.child = t;
	}
	function Js(e, t, n, r) {
		return r !== null && ka(r), Fa(t, e.child, null, n), e = qs(t, t.pendingProps.children), e.flags |= 2, t.memoizedState = null, e;
	}
	function Ys(e, t, n, r, i, o, s) {
		if (n) return t.flags & 256 ? (t.flags &= -257, r = Cs(Error(a(422))), Js(e, t, s, r)) : t.memoizedState === null ? (o = r.fallback, i = t.mode, r = Ql({
			mode: "visible",
			children: r.children
		}, i, 0, null), o = Zl(o, i, s, null), o.flags |= 2, r.return = t, o.return = t, r.sibling = o, t.child = r, t.mode & 1 && Fa(t, e.child, null, s), t.child.memoizedState = Gs(s), t.memoizedState = Ws, o) : (t.child = e.child, t.flags |= 128, null);
		if (!(t.mode & 1)) return Js(e, t, s, null);
		if (i.data === "$!") {
			if (r = i.nextSibling && i.nextSibling.dataset, r) var c = r.dgst;
			return r = c, o = Error(a(419)), r = Cs(o, r, void 0), Js(e, t, s, r);
		}
		if (c = (s & e.childLanes) !== 0, Ms || c) {
			if (r = Vc, r !== null) {
				switch (s & -s) {
					case 4:
						i = 2;
						break;
					case 16:
						i = 8;
						break;
					case 64:
					case 128:
					case 256:
					case 512:
					case 1024:
					case 2048:
					case 4096:
					case 8192:
					case 16384:
					case 32768:
					case 65536:
					case 131072:
					case 262144:
					case 524288:
					case 1048576:
					case 2097152:
					case 4194304:
					case 8388608:
					case 16777216:
					case 33554432:
					case 67108864:
						i = 32;
						break;
					case 536870912:
						i = 268435456;
						break;
					default: i = 0;
				}
				i = (i & (r.suspendedLanes | s)) === 0 ? i : 0, i !== 0 && i !== o.retryLane && (o.retryLane = i, Ya(e, i), ml(r, e, i, -1));
			}
			return Ol(), r = Cs(Error(a(421))), Js(e, t, s, r);
		}
		return i.data === "$?" ? (t.flags |= 128, t.child = e.child, t = Vl.bind(null, e), i._reactRetry = t, null) : (e = o.treeContext, ya = Oi(i.nextSibling), va = t, Y = !0, ba = null, e !== null && (la[ua++] = fa, la[ua++] = pa, la[ua++] = da, fa = e.id, pa = e.overflow, da = t), t = qs(t, r.children), t.flags |= 4096, t);
	}
	function Xs(e, t, n) {
		e.lanes |= t;
		var r = e.alternate;
		r !== null && (r.lanes |= t), Ua(e.return, t, n);
	}
	function Zs(e, t, n, r, i) {
		var a = e.memoizedState;
		a === null ? e.memoizedState = {
			isBackwards: t,
			rendering: null,
			renderingStartTime: 0,
			last: r,
			tail: n,
			tailMode: i
		} : (a.isBackwards = t, a.rendering = null, a.renderingStartTime = 0, a.last = r, a.tail = n, a.tailMode = i);
	}
	function Qs(e, t, n) {
		var r = t.pendingProps, i = r.revealOrder, a = r.tail;
		if (Ns(e, t, r.children, n), r = X.current, r & 2) r = r & 1 | 2, t.flags |= 128;
		else {
			if (e !== null && e.flags & 128) a: for (e = t.child; e !== null;) {
				if (e.tag === 13) e.memoizedState !== null && Xs(e, n, t);
				else if (e.tag === 19) Xs(e, n, t);
				else if (e.child !== null) {
					e.child.return = e, e = e.child;
					continue;
				}
				if (e === t) break a;
				for (; e.sibling === null;) {
					if (e.return === null || e.return === t) break a;
					e = e.return;
				}
				e.sibling.return = e.return, e = e.sibling;
			}
			r &= 1;
		}
		if (q(X, r), !(t.mode & 1)) t.memoizedState = null;
		else switch (i) {
			case "forwards":
				for (n = t.child, i = null; n !== null;) e = n.alternate, e !== null && ho(e) === null && (i = n), n = n.sibling;
				n = i, n === null ? (i = t.child, t.child = null) : (i = n.sibling, n.sibling = null), Zs(t, !1, i, n, a);
				break;
			case "backwards":
				for (n = null, i = t.child, t.child = null; i !== null;) {
					if (e = i.alternate, e !== null && ho(e) === null) {
						t.child = i;
						break;
					}
					e = i.sibling, i.sibling = n, n = i, i = e;
				}
				Zs(t, !0, n, null, a);
				break;
			case "together":
				Zs(t, !1, null, null, void 0);
				break;
			default: t.memoizedState = null;
		}
		return t.child;
	}
	function $s(e, t) {
		!(t.mode & 1) && e !== null && (e.alternate = null, t.alternate = null, t.flags |= 2);
	}
	function ec(e, t, n) {
		if (e !== null && (t.dependencies = e.dependencies), Jc |= t.lanes, (n & t.childLanes) === 0) return null;
		if (e !== null && t.child !== e.child) throw Error(a(153));
		if (t.child !== null) {
			for (e = t.child, n = Yl(e, e.pendingProps), t.child = n, n.return = t; e.sibling !== null;) e = e.sibling, n = n.sibling = Yl(e, e.pendingProps), n.return = t;
			n.sibling = null;
		}
		return t.child;
	}
	function tc(e, t, n) {
		switch (t.tag) {
			case 3:
				Hs(t), Oa();
				break;
			case 5:
				po(t);
				break;
			case 1:
				qi(t.type) && Zi(t);
				break;
			case 4:
				uo(t, t.stateNode.containerInfo);
				break;
			case 10:
				var r = t.type._context, i = t.memoizedProps.value;
				q(La, r._currentValue), r._currentValue = i;
				break;
			case 13:
				if (r = t.memoizedState, r !== null) return r.dehydrated === null ? (n & t.child.childLanes) === 0 ? (q(X, X.current & 1), e = ec(e, t, n), e === null ? null : e.sibling) : Ks(e, t, n) : (q(X, X.current & 1), t.flags |= 128, null);
				q(X, X.current & 1);
				break;
			case 19:
				if (r = (n & t.childLanes) !== 0, e.flags & 128) {
					if (r) return Qs(e, t, n);
					t.flags |= 128;
				}
				if (i = t.memoizedState, i !== null && (i.rendering = null, i.tail = null, i.lastEffect = null), q(X, X.current), r) break;
				return null;
			case 22:
			case 23: return t.lanes = 0, Ls(e, t, n);
		}
		return ec(e, t, n);
	}
	var nc = function(e, t) {
		for (var n = t.child; n !== null;) {
			if (n.tag === 5 || n.tag === 6) e.appendChild(n.stateNode);
			else if (n.tag !== 4 && n.child !== null) {
				n.child.return = n, n = n.child;
				continue;
			}
			if (n === t) break;
			for (; n.sibling === null;) {
				if (n.return === null || n.return === t) return;
				n = n.return;
			}
			n.sibling.return = n.return, n = n.sibling;
		}
	}, rc = function(e, t, n, r) {
		var i = e.memoizedProps;
		if (i !== r) {
			e = t.stateNode, lo(oo.current);
			var a = null;
			switch (n) {
				case "input":
					i = he(e, i), r = he(e, r), a = [];
					break;
				case "select":
					i = P({}, i, { value: void 0 }), r = P({}, r, { value: void 0 }), a = [];
					break;
				case "textarea":
					i = Ce(e, i), r = Ce(e, r), a = [];
					break;
				default: typeof i.onClick != "function" && typeof r.onClick == "function" && (e.onclick = vi);
			}
			Le(n, r);
			var o;
			for (u in n = null, i) if (!r.hasOwnProperty(u) && i.hasOwnProperty(u) && i[u] != null) {
				if (u === "style") {
					var c = i[u];
					for (o in c) c.hasOwnProperty(o) && (n ||= {}, n[o] = "");
				} else u !== "dangerouslySetInnerHTML" && u !== "children" && u !== "suppressContentEditableWarning" && u !== "suppressHydrationWarning" && u !== "autoFocus" && (s.hasOwnProperty(u) ? a ||= [] : (a ||= []).push(u, null));
			}
			for (u in r) {
				var l = r[u];
				if (c = i?.[u], r.hasOwnProperty(u) && l !== c && (l != null || c != null)) {
					if (u === "style") {
						if (c) {
							for (o in c) !c.hasOwnProperty(o) || l && l.hasOwnProperty(o) || (n ||= {}, n[o] = "");
							for (o in l) l.hasOwnProperty(o) && c[o] !== l[o] && (n ||= {}, n[o] = l[o]);
						} else n || (a ||= [], a.push(u, n)), n = l;
					} else u === "dangerouslySetInnerHTML" ? (l = l ? l.__html : void 0, c = c ? c.__html : void 0, l != null && c !== l && (a ||= []).push(u, l)) : u === "children" ? typeof l != "string" && typeof l != "number" || (a ||= []).push(u, "" + l) : u !== "suppressContentEditableWarning" && u !== "suppressHydrationWarning" && (s.hasOwnProperty(u) ? (l != null && u === "onScroll" && W("scroll", e), a || c === l || (a = [])) : (a ||= []).push(u, l));
				}
			}
			n && (a ||= []).push("style", n);
			var u = a;
			(t.updateQueue = u) && (t.flags |= 4);
		}
	}, ic = function(e, t, n, r) {
		n !== r && (t.flags |= 4);
	};
	function ac(e, t) {
		if (!Y) switch (e.tailMode) {
			case "hidden":
				t = e.tail;
				for (var n = null; t !== null;) t.alternate !== null && (n = t), t = t.sibling;
				n === null ? e.tail = null : n.sibling = null;
				break;
			case "collapsed":
				n = e.tail;
				for (var r = null; n !== null;) n.alternate !== null && (r = n), n = n.sibling;
				r === null ? t || e.tail === null ? e.tail = null : e.tail.sibling = null : r.sibling = null;
		}
	}
	function oc(e) {
		var t = e.alternate !== null && e.alternate.child === e.child, n = 0, r = 0;
		if (t) for (var i = e.child; i !== null;) n |= i.lanes | i.childLanes, r |= i.subtreeFlags & 14680064, r |= i.flags & 14680064, i.return = e, i = i.sibling;
		else for (i = e.child; i !== null;) n |= i.lanes | i.childLanes, r |= i.subtreeFlags, r |= i.flags, i.return = e, i = i.sibling;
		return e.subtreeFlags |= r, e.childLanes = n, t;
	}
	function sc(e, t, n) {
		var r = t.pendingProps;
		switch (_a(t), t.tag) {
			case 2:
			case 16:
			case 15:
			case 0:
			case 11:
			case 7:
			case 8:
			case 12:
			case 9:
			case 14: return oc(t), null;
			case 1: return qi(t.type) && Ji(), oc(t), null;
			case 3: return r = t.stateNode, fo(), K(J), K(Wi), _o(), r.pendingContext && (r.context = r.pendingContext, r.pendingContext = null), (e === null || e.child === null) && (Ea(t) ? t.flags |= 4 : e === null || e.memoizedState.isDehydrated && !(t.flags & 256) || (t.flags |= 1024, ba !== null && (vl(ba), ba = null))), oc(t), null;
			case 5:
				mo(t);
				var i = lo(co.current);
				if (n = t.type, e !== null && t.stateNode != null) rc(e, t, n, r, i), e.ref !== t.ref && (t.flags |= 512, t.flags |= 2097152);
				else {
					if (!r) {
						if (t.stateNode === null) throw Error(a(166));
						return oc(t), null;
					}
					if (e = lo(oo.current), Ea(t)) {
						r = t.stateNode, n = t.type;
						var o = t.memoizedProps;
						switch (r[G] = t, r[ji] = o, e = !!(t.mode & 1), n) {
							case "dialog":
								W("cancel", r), W("close", r);
								break;
							case "iframe":
							case "object":
							case "embed":
								W("load", r);
								break;
							case "video":
							case "audio":
								for (i = 0; i < ti.length; i++) W(ti[i], r);
								break;
							case "source":
								W("error", r);
								break;
							case "img":
							case "image":
							case "link":
								W("error", r), W("load", r);
								break;
							case "details":
								W("toggle", r);
								break;
							case "input":
								ge(r, o), W("invalid", r);
								break;
							case "select":
								r._wrapperState = { wasMultiple: !!o.multiple }, W("invalid", r);
								break;
							case "textarea": we(r, o), W("invalid", r);
						}
						for (var c in Le(n, o), i = null, o) if (o.hasOwnProperty(c)) {
							var l = o[c];
							c === "children" ? typeof l == "string" ? r.textContent !== l && (!0 !== o.suppressHydrationWarning && _i(r.textContent, l, e), i = ["children", l]) : typeof l == "number" && r.textContent !== "" + l && (!0 !== o.suppressHydrationWarning && _i(r.textContent, l, e), i = ["children", "" + l]) : s.hasOwnProperty(c) && l != null && c === "onScroll" && W("scroll", r);
						}
						switch (n) {
							case "input":
								I(r), ye(r, o, !0);
								break;
							case "textarea":
								I(r), Ee(r);
								break;
							case "select":
							case "option": break;
							default: typeof o.onClick == "function" && (r.onclick = vi);
						}
						r = i, t.updateQueue = r, r !== null && (t.flags |= 4);
					} else {
						c = i.nodeType === 9 ? i : i.ownerDocument, e === "http://www.w3.org/1999/xhtml" && (e = De(n)), e === "http://www.w3.org/1999/xhtml" ? n === "script" ? (e = c.createElement("div"), e.innerHTML = "<script><\/script>", e = e.removeChild(e.firstChild)) : typeof r.is == "string" ? e = c.createElement(n, { is: r.is }) : (e = c.createElement(n), n === "select" && (c = e, r.multiple ? c.multiple = !0 : r.size && (c.size = r.size))) : e = c.createElementNS(e, n), e[G] = t, e[ji] = r, nc(e, t, !1, !1), t.stateNode = e;
						a: {
							switch (c = Re(n, r), n) {
								case "dialog":
									W("cancel", e), W("close", e), i = r;
									break;
								case "iframe":
								case "object":
								case "embed":
									W("load", e), i = r;
									break;
								case "video":
								case "audio":
									for (i = 0; i < ti.length; i++) W(ti[i], e);
									i = r;
									break;
								case "source":
									W("error", e), i = r;
									break;
								case "img":
								case "image":
								case "link":
									W("error", e), W("load", e), i = r;
									break;
								case "details":
									W("toggle", e), i = r;
									break;
								case "input":
									ge(e, r), i = he(e, r), W("invalid", e);
									break;
								case "option":
									i = r;
									break;
								case "select":
									e._wrapperState = { wasMultiple: !!r.multiple }, i = P({}, r, { value: void 0 }), W("invalid", e);
									break;
								case "textarea":
									we(e, r), i = Ce(e, r), W("invalid", e);
									break;
								default: i = r;
							}
							for (o in Le(n, i), l = i, l) if (l.hasOwnProperty(o)) {
								var u = l[o];
								o === "style" ? Fe(e, u) : o === "dangerouslySetInnerHTML" ? (u = u ? u.__html : void 0, u != null && Ae(e, u)) : o === "children" ? typeof u == "string" ? (n !== "textarea" || u !== "") && je(e, u) : typeof u == "number" && je(e, "" + u) : o !== "suppressContentEditableWarning" && o !== "suppressHydrationWarning" && o !== "autoFocus" && (s.hasOwnProperty(o) ? u != null && o === "onScroll" && W("scroll", e) : u != null && S(e, o, u, c));
							}
							switch (n) {
								case "input":
									I(e), ye(e, r, !1);
									break;
								case "textarea":
									I(e), Ee(e);
									break;
								case "option":
									r.value != null && e.setAttribute("value", "" + fe(r.value));
									break;
								case "select":
									e.multiple = !!r.multiple, o = r.value, o == null ? r.defaultValue != null && Se(e, !!r.multiple, r.defaultValue, !0) : Se(e, !!r.multiple, o, !1);
									break;
								default: typeof i.onClick == "function" && (e.onclick = vi);
							}
							switch (n) {
								case "button":
								case "input":
								case "select":
								case "textarea":
									r = !!r.autoFocus;
									break a;
								case "img":
									r = !0;
									break a;
								default: r = !1;
							}
						}
						r && (t.flags |= 4);
					}
					t.ref !== null && (t.flags |= 512, t.flags |= 2097152);
				}
				return oc(t), null;
			case 6:
				if (e && t.stateNode != null) ic(e, t, e.memoizedProps, r);
				else {
					if (typeof r != "string" && t.stateNode === null) throw Error(a(166));
					if (n = lo(co.current), lo(oo.current), Ea(t)) {
						if (r = t.stateNode, n = t.memoizedProps, r[G] = t, (o = r.nodeValue !== n) && (e = va, e !== null)) switch (e.tag) {
							case 3:
								_i(r.nodeValue, n, !!(e.mode & 1));
								break;
							case 5: !0 !== e.memoizedProps.suppressHydrationWarning && _i(r.nodeValue, n, !!(e.mode & 1));
						}
						o && (t.flags |= 4);
					} else r = (n.nodeType === 9 ? n : n.ownerDocument).createTextNode(r), r[G] = t, t.stateNode = r;
				}
				return oc(t), null;
			case 13:
				if (K(X), r = t.memoizedState, e === null || e.memoizedState !== null && e.memoizedState.dehydrated !== null) {
					if (Y && ya !== null && t.mode & 1 && !(t.flags & 128)) Da(), Oa(), t.flags |= 98560, o = !1;
					else if (o = Ea(t), r !== null && r.dehydrated !== null) {
						if (e === null) {
							if (!o) throw Error(a(318));
							if (o = t.memoizedState, o = o === null ? null : o.dehydrated, !o) throw Error(a(317));
							o[G] = t;
						} else Oa(), !(t.flags & 128) && (t.memoizedState = null), t.flags |= 4;
						oc(t), o = !1;
					} else ba !== null && (vl(ba), ba = null), o = !0;
					if (!o) return t.flags & 65536 ? t : null;
				}
				return t.flags & 128 ? (t.lanes = n, t) : (r = r !== null, r !== (e !== null && e.memoizedState !== null) && r && (t.child.flags |= 8192, t.mode & 1 && (e === null || X.current & 1 ? Kc === 0 && (Kc = 3) : Ol())), t.updateQueue !== null && (t.flags |= 4), oc(t), null);
			case 4: return fo(), e === null && si(t.stateNode.containerInfo), oc(t), null;
			case 10: return Ha(t.type._context), oc(t), null;
			case 17: return qi(t.type) && Ji(), oc(t), null;
			case 19:
				if (K(X), o = t.memoizedState, o === null) return oc(t), null;
				if (r = !!(t.flags & 128), c = o.rendering, c === null) {
					if (r) ac(o, !1);
					else {
						if (Kc !== 0 || e !== null && e.flags & 128) for (e = t.child; e !== null;) {
							if (c = ho(e), c !== null) {
								for (t.flags |= 128, ac(o, !1), r = c.updateQueue, r !== null && (t.updateQueue = r, t.flags |= 4), t.subtreeFlags = 0, r = n, n = t.child; n !== null;) o = n, e = r, o.flags &= 14680066, c = o.alternate, c === null ? (o.childLanes = 0, o.lanes = e, o.child = null, o.subtreeFlags = 0, o.memoizedProps = null, o.memoizedState = null, o.updateQueue = null, o.dependencies = null, o.stateNode = null) : (o.childLanes = c.childLanes, o.lanes = c.lanes, o.child = c.child, o.subtreeFlags = 0, o.deletions = null, o.memoizedProps = c.memoizedProps, o.memoizedState = c.memoizedState, o.updateQueue = c.updateQueue, o.type = c.type, e = c.dependencies, o.dependencies = e === null ? null : {
									lanes: e.lanes,
									firstContext: e.firstContext
								}), n = n.sibling;
								return q(X, X.current & 1 | 2), t.child;
							}
							e = e.sibling;
						}
						o.tail !== null && _t() > el && (t.flags |= 128, r = !0, ac(o, !1), t.lanes = 4194304);
					}
				} else {
					if (!r) {
						if (e = ho(c), e !== null) {
							if (t.flags |= 128, r = !0, n = e.updateQueue, n !== null && (t.updateQueue = n, t.flags |= 4), ac(o, !0), o.tail === null && o.tailMode === "hidden" && !c.alternate && !Y) return oc(t), null;
						} else 2 * _t() - o.renderingStartTime > el && n !== 1073741824 && (t.flags |= 128, r = !0, ac(o, !1), t.lanes = 4194304);
					}
					o.isBackwards ? (c.sibling = t.child, t.child = c) : (n = o.last, n === null ? t.child = c : n.sibling = c, o.last = c);
				}
				return o.tail === null ? (oc(t), null) : (t = o.tail, o.rendering = t, o.tail = t.sibling, o.renderingStartTime = _t(), t.sibling = null, n = X.current, q(X, r ? n & 1 | 2 : n & 1), t);
			case 22:
			case 23: return wl(), r = t.memoizedState !== null, e !== null && e.memoizedState !== null !== r && (t.flags |= 8192), r && t.mode & 1 ? Wc & 1073741824 && (oc(t), t.subtreeFlags & 6 && (t.flags |= 8192)) : oc(t), null;
			case 24: return null;
			case 25: return null;
		}
		throw Error(a(156, t.tag));
	}
	function cc(e, t) {
		switch (_a(t), t.tag) {
			case 1: return qi(t.type) && Ji(), e = t.flags, e & 65536 ? (t.flags = e & -65537 | 128, t) : null;
			case 3: return fo(), K(J), K(Wi), _o(), e = t.flags, e & 65536 && !(e & 128) ? (t.flags = e & -65537 | 128, t) : null;
			case 5: return mo(t), null;
			case 13:
				if (K(X), e = t.memoizedState, e !== null && e.dehydrated !== null) {
					if (t.alternate === null) throw Error(a(340));
					Oa();
				}
				return e = t.flags, e & 65536 ? (t.flags = e & -65537 | 128, t) : null;
			case 19: return K(X), null;
			case 4: return fo(), null;
			case 10: return Ha(t.type._context), null;
			case 22:
			case 23: return wl(), null;
			case 24: return null;
			default: return null;
		}
	}
	var lc = !1, uc = !1, dc = typeof WeakSet == "function" ? WeakSet : Set, Q = null;
	function fc(e, t) {
		var n = e.ref;
		if (n !== null) {
			if (typeof n == "function") try {
				n(null);
			} catch (n) {
				Rl(e, t, n);
			}
			else n.current = null;
		}
	}
	function pc(e, t, n) {
		try {
			n();
		} catch (n) {
			Rl(e, t, n);
		}
	}
	var mc = !1;
	function hc(e, t) {
		if (yi = fn, e = Nr(), Pr(e)) {
			if ("selectionStart" in e) var n = {
				start: e.selectionStart,
				end: e.selectionEnd
			};
			else a: {
				n = (n = e.ownerDocument) && n.defaultView || window;
				var r = n.getSelection && n.getSelection();
				if (r && r.rangeCount !== 0) {
					n = r.anchorNode;
					var i = r.anchorOffset, o = r.focusNode;
					r = r.focusOffset;
					try {
						n.nodeType, o.nodeType;
					} catch {
						n = null;
						break a;
					}
					var s = 0, c = -1, l = -1, u = 0, d = 0, f = e, p = null;
					b: for (;;) {
						for (var m; f !== n || i !== 0 && f.nodeType !== 3 || (c = s + i), f !== o || r !== 0 && f.nodeType !== 3 || (l = s + r), f.nodeType === 3 && (s += f.nodeValue.length), (m = f.firstChild) !== null;) p = f, f = m;
						for (;;) {
							if (f === e) break b;
							if (p === n && ++u === i && (c = s), p === o && ++d === r && (l = s), (m = f.nextSibling) !== null) break;
							f = p, p = f.parentNode;
						}
						f = m;
					}
					n = c === -1 || l === -1 ? null : {
						start: c,
						end: l
					};
				} else n = null;
			}
			n ||= {
				start: 0,
				end: 0
			};
		} else n = null;
		for (bi = {
			focusedElem: e,
			selectionRange: n
		}, fn = !1, Q = t; Q !== null;) if (t = Q, e = t.child, t.subtreeFlags & 1028 && e !== null) e.return = t, Q = e;
		else for (; Q !== null;) {
			t = Q;
			try {
				var h = t.alternate;
				if (t.flags & 1024) switch (t.tag) {
					case 0:
					case 11:
					case 15: break;
					case 1:
						if (h !== null) {
							var g = h.memoizedProps, _ = h.memoizedState, v = t.stateNode;
							v.__reactInternalSnapshotBeforeUpdate = v.getSnapshotBeforeUpdate(t.elementType === t.type ? g : hs(t.type, g), _);
						}
						break;
					case 3:
						var y = t.stateNode.containerInfo;
						y.nodeType === 1 ? y.textContent = "" : y.nodeType === 9 && y.documentElement && y.removeChild(y.documentElement);
						break;
					case 5:
					case 6:
					case 4:
					case 17: break;
					default: throw Error(a(163));
				}
			} catch (e) {
				Rl(t, t.return, e);
			}
			if (e = t.sibling, e !== null) {
				e.return = t.return, Q = e;
				break;
			}
			Q = t.return;
		}
		return h = mc, mc = !1, h;
	}
	function gc(e, t, n) {
		var r = t.updateQueue;
		if (r = r === null ? null : r.lastEffect, r !== null) {
			var i = r = r.next;
			do {
				if ((i.tag & e) === e) {
					var a = i.destroy;
					i.destroy = void 0, a !== void 0 && pc(t, n, a);
				}
				i = i.next;
			} while (i !== r);
		}
	}
	function _c(e, t) {
		if (t = t.updateQueue, t = t === null ? null : t.lastEffect, t !== null) {
			var n = t = t.next;
			do {
				if ((n.tag & e) === e) {
					var r = n.create;
					n.destroy = r();
				}
				n = n.next;
			} while (n !== t);
		}
	}
	function vc(e) {
		var t = e.ref;
		if (t !== null) {
			var n = e.stateNode;
			switch (e.tag) {
				case 5:
					e = n;
					break;
				default: e = n;
			}
			typeof t == "function" ? t(e) : t.current = e;
		}
	}
	function yc(e) {
		var t = e.alternate;
		t !== null && (e.alternate = null, yc(t)), e.child = null, e.deletions = null, e.sibling = null, e.tag === 5 && (t = e.stateNode, t !== null && (delete t[G], delete t[ji], delete t[Ni], delete t[Pi], delete t[Fi])), e.stateNode = null, e.return = null, e.dependencies = null, e.memoizedProps = null, e.memoizedState = null, e.pendingProps = null, e.stateNode = null, e.updateQueue = null;
	}
	function bc(e) {
		return e.tag === 5 || e.tag === 3 || e.tag === 4;
	}
	function xc(e) {
		a: for (;;) {
			for (; e.sibling === null;) {
				if (e.return === null || bc(e.return)) return null;
				e = e.return;
			}
			for (e.sibling.return = e.return, e = e.sibling; e.tag !== 5 && e.tag !== 6 && e.tag !== 18;) {
				if (e.flags & 2 || e.child === null || e.tag === 4) continue a;
				e.child.return = e, e = e.child;
			}
			if (!(e.flags & 2)) return e.stateNode;
		}
	}
	function Sc(e, t, n) {
		var r = e.tag;
		if (r === 5 || r === 6) e = e.stateNode, t ? n.nodeType === 8 ? n.parentNode.insertBefore(e, t) : n.insertBefore(e, t) : (n.nodeType === 8 ? (t = n.parentNode, t.insertBefore(e, n)) : (t = n, t.appendChild(e)), n = n._reactRootContainer, n != null || t.onclick !== null || (t.onclick = vi));
		else if (r !== 4 && (e = e.child, e !== null)) for (Sc(e, t, n), e = e.sibling; e !== null;) Sc(e, t, n), e = e.sibling;
	}
	function Cc(e, t, n) {
		var r = e.tag;
		if (r === 5 || r === 6) e = e.stateNode, t ? n.insertBefore(e, t) : n.appendChild(e);
		else if (r !== 4 && (e = e.child, e !== null)) for (Cc(e, t, n), e = e.sibling; e !== null;) Cc(e, t, n), e = e.sibling;
	}
	var wc = null, Tc = !1;
	function Ec(e, t, n) {
		for (n = n.child; n !== null;) Dc(e, t, n), n = n.sibling;
	}
	function Dc(e, t, n) {
		if (Tt && typeof Tt.onCommitFiberUnmount == "function") try {
			Tt.onCommitFiberUnmount(wt, n);
		} catch {}
		switch (n.tag) {
			case 5: uc || fc(n, t);
			case 6:
				var r = wc, i = Tc;
				wc = null, Ec(e, t, n), wc = r, Tc = i, wc !== null && (Tc ? (e = wc, n = n.stateNode, e.nodeType === 8 ? e.parentNode.removeChild(n) : e.removeChild(n)) : wc.removeChild(n.stateNode));
				break;
			case 18:
				wc !== null && (Tc ? (e = wc, n = n.stateNode, e.nodeType === 8 ? Di(e.parentNode, n) : e.nodeType === 1 && Di(e, n), un(e)) : Di(wc, n.stateNode));
				break;
			case 4:
				r = wc, i = Tc, wc = n.stateNode.containerInfo, Tc = !0, Ec(e, t, n), wc = r, Tc = i;
				break;
			case 0:
			case 11:
			case 14:
			case 15:
				if (!uc && (r = n.updateQueue, r !== null && (r = r.lastEffect, r !== null))) {
					i = r = r.next;
					do {
						var a = i, o = a.destroy;
						a = a.tag, o !== void 0 && (a & 2 || a & 4) && pc(n, t, o), i = i.next;
					} while (i !== r);
				}
				Ec(e, t, n);
				break;
			case 1:
				if (!uc && (fc(n, t), r = n.stateNode, typeof r.componentWillUnmount == "function")) try {
					r.props = n.memoizedProps, r.state = n.memoizedState, r.componentWillUnmount();
				} catch (e) {
					Rl(n, t, e);
				}
				Ec(e, t, n);
				break;
			case 21:
				Ec(e, t, n);
				break;
			case 22:
				n.mode & 1 ? (uc = (r = uc) || n.memoizedState !== null, Ec(e, t, n), uc = r) : Ec(e, t, n);
				break;
			default: Ec(e, t, n);
		}
	}
	function Oc(e) {
		var t = e.updateQueue;
		if (t !== null) {
			e.updateQueue = null;
			var n = e.stateNode;
			n === null && (n = e.stateNode = new dc()), t.forEach(function(t) {
				var r = Hl.bind(null, e, t);
				n.has(t) || (n.add(t), t.then(r, r));
			});
		}
	}
	function kc(e, t) {
		var n = t.deletions;
		if (n !== null) for (var r = 0; r < n.length; r++) {
			var i = n[r];
			try {
				var o = e, s = t, c = s;
				a: for (; c !== null;) {
					switch (c.tag) {
						case 5:
							wc = c.stateNode, Tc = !1;
							break a;
						case 3:
							wc = c.stateNode.containerInfo, Tc = !0;
							break a;
						case 4:
							wc = c.stateNode.containerInfo, Tc = !0;
							break a;
					}
					c = c.return;
				}
				if (wc === null) throw Error(a(160));
				Dc(o, s, i), wc = null, Tc = !1;
				var l = i.alternate;
				l !== null && (l.return = null), i.return = null;
			} catch (e) {
				Rl(i, t, e);
			}
		}
		if (t.subtreeFlags & 12854) for (t = t.child; t !== null;) Ac(t, e), t = t.sibling;
	}
	function Ac(e, t) {
		var n = e.alternate, r = e.flags;
		switch (e.tag) {
			case 0:
			case 11:
			case 14:
			case 15:
				if (kc(t, e), jc(e), r & 4) {
					try {
						gc(3, e, e.return), _c(3, e);
					} catch (t) {
						Rl(e, e.return, t);
					}
					try {
						gc(5, e, e.return);
					} catch (t) {
						Rl(e, e.return, t);
					}
				}
				break;
			case 1:
				kc(t, e), jc(e), r & 512 && n !== null && fc(n, n.return);
				break;
			case 5:
				if (kc(t, e), jc(e), r & 512 && n !== null && fc(n, n.return), e.flags & 32) {
					var i = e.stateNode;
					try {
						je(i, "");
					} catch (t) {
						Rl(e, e.return, t);
					}
				}
				if (r & 4 && (i = e.stateNode, i != null)) {
					var o = e.memoizedProps, s = n === null ? o : n.memoizedProps, c = e.type, l = e.updateQueue;
					if (e.updateQueue = null, l !== null) try {
						c === "input" && o.type === "radio" && o.name != null && _e(i, o), Re(c, s);
						var u = Re(c, o);
						for (s = 0; s < l.length; s += 2) {
							var d = l[s], f = l[s + 1];
							d === "style" ? Fe(i, f) : d === "dangerouslySetInnerHTML" ? Ae(i, f) : d === "children" ? je(i, f) : S(i, d, f, u);
						}
						switch (c) {
							case "input":
								ve(i, o);
								break;
							case "textarea":
								Te(i, o);
								break;
							case "select":
								var p = i._wrapperState.wasMultiple;
								i._wrapperState.wasMultiple = !!o.multiple;
								var m = o.value;
								m == null ? p !== !!o.multiple && (o.defaultValue == null ? Se(i, !!o.multiple, o.multiple ? [] : "", !1) : Se(i, !!o.multiple, o.defaultValue, !0)) : Se(i, !!o.multiple, m, !1);
						}
						i[ji] = o;
					} catch (t) {
						Rl(e, e.return, t);
					}
				}
				break;
			case 6:
				if (kc(t, e), jc(e), r & 4) {
					if (e.stateNode === null) throw Error(a(162));
					i = e.stateNode, o = e.memoizedProps;
					try {
						i.nodeValue = o;
					} catch (t) {
						Rl(e, e.return, t);
					}
				}
				break;
			case 3:
				if (kc(t, e), jc(e), r & 4 && n !== null && n.memoizedState.isDehydrated) try {
					un(t.containerInfo);
				} catch (t) {
					Rl(e, e.return, t);
				}
				break;
			case 4:
				kc(t, e), jc(e);
				break;
			case 13:
				kc(t, e), jc(e), i = e.child, i.flags & 8192 && (o = i.memoizedState !== null, i.stateNode.isHidden = o, !o || i.alternate !== null && i.alternate.memoizedState !== null || ($c = _t())), r & 4 && Oc(e);
				break;
			case 22:
				if (d = n !== null && n.memoizedState !== null, e.mode & 1 ? (uc = (u = uc) || d, kc(t, e), uc = u) : kc(t, e), jc(e), r & 8192) {
					if (u = e.memoizedState !== null, (e.stateNode.isHidden = u) && !d && e.mode & 1) for (Q = e, d = e.child; d !== null;) {
						for (f = Q = d; Q !== null;) {
							switch (p = Q, m = p.child, p.tag) {
								case 0:
								case 11:
								case 14:
								case 15:
									gc(4, p, p.return);
									break;
								case 1:
									fc(p, p.return);
									var h = p.stateNode;
									if (typeof h.componentWillUnmount == "function") {
										r = p, n = p.return;
										try {
											t = r, h.props = t.memoizedProps, h.state = t.memoizedState, h.componentWillUnmount();
										} catch (e) {
											Rl(r, n, e);
										}
									}
									break;
								case 5:
									fc(p, p.return);
									break;
								case 22: if (p.memoizedState !== null) {
									Fc(f);
									continue;
								}
							}
							m === null ? Fc(f) : (m.return = p, Q = m);
						}
						d = d.sibling;
					}
					a: for (d = null, f = e;;) {
						if (f.tag === 5) {
							if (d === null) {
								d = f;
								try {
									i = f.stateNode, u ? (o = i.style, typeof o.setProperty == "function" ? o.setProperty("display", "none", "important") : o.display = "none") : (c = f.stateNode, l = f.memoizedProps.style, s = l != null && l.hasOwnProperty("display") ? l.display : null, c.style.display = Pe("display", s));
								} catch (t) {
									Rl(e, e.return, t);
								}
							}
						} else if (f.tag === 6) {
							if (d === null) try {
								f.stateNode.nodeValue = u ? "" : f.memoizedProps;
							} catch (t) {
								Rl(e, e.return, t);
							}
						} else if ((f.tag !== 22 && f.tag !== 23 || f.memoizedState === null || f === e) && f.child !== null) {
							f.child.return = f, f = f.child;
							continue;
						}
						if (f === e) break a;
						for (; f.sibling === null;) {
							if (f.return === null || f.return === e) break a;
							d === f && (d = null), f = f.return;
						}
						d === f && (d = null), f.sibling.return = f.return, f = f.sibling;
					}
				}
				break;
			case 19:
				kc(t, e), jc(e), r & 4 && Oc(e);
				break;
			case 21: break;
			default: kc(t, e), jc(e);
		}
	}
	function jc(e) {
		var t = e.flags;
		if (t & 2) {
			try {
				a: {
					for (var n = e.return; n !== null;) {
						if (bc(n)) {
							var r = n;
							break a;
						}
						n = n.return;
					}
					throw Error(a(160));
				}
				switch (r.tag) {
					case 5:
						var i = r.stateNode;
						r.flags & 32 && (je(i, ""), r.flags &= -33), Cc(e, xc(e), i);
						break;
					case 3:
					case 4:
						var o = r.stateNode.containerInfo;
						Sc(e, xc(e), o);
						break;
					default: throw Error(a(161));
				}
			} catch (t) {
				Rl(e, e.return, t);
			}
			e.flags &= -3;
		}
		t & 4096 && (e.flags &= -4097);
	}
	function Mc(e, t, n) {
		Q = e, Nc(e, t, n);
	}
	function Nc(e, t, n) {
		for (var r = !!(e.mode & 1); Q !== null;) {
			var i = Q, a = i.child;
			if (i.tag === 22 && r) {
				var o = i.memoizedState !== null || lc;
				if (!o) {
					var s = i.alternate, c = s !== null && s.memoizedState !== null || uc;
					s = lc;
					var l = uc;
					if (lc = o, (uc = c) && !l) for (Q = i; Q !== null;) o = Q, c = o.child, o.tag === 22 && o.memoizedState !== null || c === null ? Ic(i) : (c.return = o, Q = c);
					for (; a !== null;) Q = a, Nc(a, t, n), a = a.sibling;
					Q = i, lc = s, uc = l;
				}
				Pc(e, t, n);
			} else i.subtreeFlags & 8772 && a !== null ? (a.return = i, Q = a) : Pc(e, t, n);
		}
	}
	function Pc(e) {
		for (; Q !== null;) {
			var t = Q;
			if (t.flags & 8772) {
				var n = t.alternate;
				try {
					if (t.flags & 8772) switch (t.tag) {
						case 0:
						case 11:
						case 15:
							uc || _c(5, t);
							break;
						case 1:
							var r = t.stateNode;
							if (t.flags & 4 && !uc) {
								if (n === null) r.componentDidMount();
								else {
									var i = t.elementType === t.type ? n.memoizedProps : hs(t.type, n.memoizedProps);
									r.componentDidUpdate(i, n.memoizedState, r.__reactInternalSnapshotBeforeUpdate);
								}
							}
							var o = t.updateQueue;
							o !== null && io(t, o, r);
							break;
						case 3:
							var s = t.updateQueue;
							if (s !== null) {
								if (n = null, t.child !== null) switch (t.child.tag) {
									case 5:
										n = t.child.stateNode;
										break;
									case 1: n = t.child.stateNode;
								}
								io(t, s, n);
							}
							break;
						case 5:
							var c = t.stateNode;
							if (n === null && t.flags & 4) {
								n = c;
								var l = t.memoizedProps;
								switch (t.type) {
									case "button":
									case "input":
									case "select":
									case "textarea":
										l.autoFocus && n.focus();
										break;
									case "img": l.src && (n.src = l.src);
								}
							}
							break;
						case 6: break;
						case 4: break;
						case 12: break;
						case 13:
							if (t.memoizedState === null) {
								var u = t.alternate;
								if (u !== null) {
									var d = u.memoizedState;
									if (d !== null) {
										var f = d.dehydrated;
										f !== null && un(f);
									}
								}
							}
							break;
						case 19:
						case 17:
						case 21:
						case 22:
						case 23:
						case 25: break;
						default: throw Error(a(163));
					}
					uc || t.flags & 512 && vc(t);
				} catch (e) {
					Rl(t, t.return, e);
				}
			}
			if (t === e) {
				Q = null;
				break;
			}
			if (n = t.sibling, n !== null) {
				n.return = t.return, Q = n;
				break;
			}
			Q = t.return;
		}
	}
	function Fc(e) {
		for (; Q !== null;) {
			var t = Q;
			if (t === e) {
				Q = null;
				break;
			}
			var n = t.sibling;
			if (n !== null) {
				n.return = t.return, Q = n;
				break;
			}
			Q = t.return;
		}
	}
	function Ic(e) {
		for (; Q !== null;) {
			var t = Q;
			try {
				switch (t.tag) {
					case 0:
					case 11:
					case 15:
						var n = t.return;
						try {
							_c(4, t);
						} catch (e) {
							Rl(t, n, e);
						}
						break;
					case 1:
						var r = t.stateNode;
						if (typeof r.componentDidMount == "function") {
							var i = t.return;
							try {
								r.componentDidMount();
							} catch (e) {
								Rl(t, i, e);
							}
						}
						var a = t.return;
						try {
							vc(t);
						} catch (e) {
							Rl(t, a, e);
						}
						break;
					case 5:
						var o = t.return;
						try {
							vc(t);
						} catch (e) {
							Rl(t, o, e);
						}
				}
			} catch (e) {
				Rl(t, t.return, e);
			}
			if (t === e) {
				Q = null;
				break;
			}
			var s = t.sibling;
			if (s !== null) {
				s.return = t.return, Q = s;
				break;
			}
			Q = t.return;
		}
	}
	var Lc = Math.ceil, Rc = C.ReactCurrentDispatcher, zc = C.ReactCurrentOwner, Bc = C.ReactCurrentBatchConfig, $ = 0, Vc = null, Hc = null, Uc = 0, Wc = 0, Gc = Hi(0), Kc = 0, qc = null, Jc = 0, Yc = 0, Xc = 0, Zc = null, Qc = null, $c = 0, el = Infinity, tl = null, nl = !1, rl = null, il = null, al = !1, ol = null, sl = 0, cl = 0, ll = null, ul = -1, dl = 0;
	function fl() {
		return $ & 6 ? _t() : ul === -1 ? ul = _t() : ul;
	}
	function pl(e) {
		return e.mode & 1 ? $ & 2 && Uc !== 0 ? Uc & -Uc : Aa.transition === null ? (e = z, e === 0 ? (e = window.event, e = e === void 0 ? 16 : vn(e.type), e) : e) : (dl === 0 && (dl = Rt()), dl) : 1;
	}
	function ml(e, t, n, r) {
		if (50 < cl) throw cl = 0, ll = null, Error(a(185));
		Bt(e, n, r), (!($ & 2) || e !== Vc) && (e === Vc && (!($ & 2) && (Yc |= n), Kc === 4 && bl(e, Uc)), hl(e, r), n === 1 && $ === 0 && !(t.mode & 1) && (el = _t() + 500, ea && ia()));
	}
	function hl(e, t) {
		var n = e.callbackNode;
		It(e, t);
		var r = Pt(e, e === Vc ? Uc : 0);
		if (r === 0) n !== null && mt(n), e.callbackNode = null, e.callbackPriority = 0;
		else if (t = r & -r, e.callbackPriority !== t) {
			if (n != null && mt(n), t === 1) e.tag === 0 ? ra(xl.bind(null, e)) : na(xl.bind(null, e)), Ti(function() {
				!($ & 6) && ia();
			}), n = null;
			else {
				switch (Ut(r)) {
					case 1:
						n = yt;
						break;
					case 4:
						n = bt;
						break;
					case 16:
						n = xt;
						break;
					case 536870912:
						n = Ct;
						break;
					default: n = xt;
				}
				n = Wl(n, gl.bind(null, e));
			}
			e.callbackPriority = t, e.callbackNode = n;
		}
	}
	function gl(e, t) {
		if (ul = -1, dl = 0, $ & 6) throw Error(a(327));
		var n = e.callbackNode;
		if (Il() && e.callbackNode !== n) return null;
		var r = Pt(e, e === Vc ? Uc : 0);
		if (r === 0) return null;
		if (r & 30 || (r & e.expiredLanes) !== 0 || t) t = kl(e, r);
		else {
			t = r;
			var i = $;
			$ |= 2;
			var o = Dl();
			(Vc !== e || Uc !== t) && (tl = null, el = _t() + 500, Tl(e, t));
			do
				try {
					jl();
					break;
				} catch (t) {
					El(e, t);
				}
			while (1);
			Va(), Rc.current = o, $ = i, Hc === null ? (Vc = null, Uc = 0, t = Kc) : t = 0;
		}
		if (t !== 0) {
			if (t === 2 && (i = Lt(e), i !== 0 && (r = i, t = _l(e, i))), t === 1) throw n = qc, Tl(e, 0), bl(e, r), hl(e, _t()), n;
			if (t === 6) bl(e, r);
			else {
				if (i = e.current.alternate, !(r & 30) && !yl(i) && (t = kl(e, r), t === 2 && (o = Lt(e), o !== 0 && (r = o, t = _l(e, o))), t === 1)) throw n = qc, Tl(e, 0), bl(e, r), hl(e, _t()), n;
				switch (e.finishedWork = i, e.finishedLanes = r, t) {
					case 0:
					case 1: throw Error(a(345));
					case 2:
						Pl(e, Qc, tl);
						break;
					case 3:
						if (bl(e, r), (r & 130023424) === r && (t = $c + 500 - _t(), 10 < t)) {
							if (Pt(e, 0) !== 0) break;
							if (i = e.suspendedLanes, (i & r) !== r) {
								fl(), e.pingedLanes |= e.suspendedLanes & i;
								break;
							}
							e.timeoutHandle = Si(Pl.bind(null, e, Qc, tl), t);
							break;
						}
						Pl(e, Qc, tl);
						break;
					case 4:
						if (bl(e, r), (r & 4194240) === r) break;
						for (t = e.eventTimes, i = -1; 0 < r;) {
							var s = 31 - Dt(r);
							o = 1 << s, s = t[s], s > i && (i = s), r &= ~o;
						}
						if (r = i, r = _t() - r, r = (120 > r ? 120 : 480 > r ? 480 : 1080 > r ? 1080 : 1920 > r ? 1920 : 3e3 > r ? 3e3 : 4320 > r ? 4320 : 1960 * Lc(r / 1960)) - r, 10 < r) {
							e.timeoutHandle = Si(Pl.bind(null, e, Qc, tl), r);
							break;
						}
						Pl(e, Qc, tl);
						break;
					case 5:
						Pl(e, Qc, tl);
						break;
					default: throw Error(a(329));
				}
			}
		}
		return hl(e, _t()), e.callbackNode === n ? gl.bind(null, e) : null;
	}
	function _l(e, t) {
		var n = Zc;
		return e.current.memoizedState.isDehydrated && (Tl(e, t).flags |= 256), e = kl(e, t), e !== 2 && (t = Qc, Qc = n, t !== null && vl(t)), e;
	}
	function vl(e) {
		Qc === null ? Qc = e : Qc.push.apply(Qc, e);
	}
	function yl(e) {
		for (var t = e;;) {
			if (t.flags & 16384) {
				var n = t.updateQueue;
				if (n !== null && (n = n.stores, n !== null)) for (var r = 0; r < n.length; r++) {
					var i = n[r], a = i.getSnapshot;
					i = i.value;
					try {
						if (!Or(a(), i)) return !1;
					} catch {
						return !1;
					}
				}
			}
			if (n = t.child, t.subtreeFlags & 16384 && n !== null) n.return = t, t = n;
			else {
				if (t === e) break;
				for (; t.sibling === null;) {
					if (t.return === null || t.return === e) return !0;
					t = t.return;
				}
				t.sibling.return = t.return, t = t.sibling;
			}
		}
		return !0;
	}
	function bl(e, t) {
		for (t &= ~Xc, t &= ~Yc, e.suspendedLanes |= t, e.pingedLanes &= ~t, e = e.expirationTimes; 0 < t;) {
			var n = 31 - Dt(t), r = 1 << n;
			e[n] = -1, t &= ~r;
		}
	}
	function xl(e) {
		if ($ & 6) throw Error(a(327));
		Il();
		var t = Pt(e, 0);
		if (!(t & 1)) return hl(e, _t()), null;
		var n = kl(e, t);
		if (e.tag !== 0 && n === 2) {
			var r = Lt(e);
			r !== 0 && (t = r, n = _l(e, r));
		}
		if (n === 1) throw n = qc, Tl(e, 0), bl(e, t), hl(e, _t()), n;
		if (n === 6) throw Error(a(345));
		return e.finishedWork = e.current.alternate, e.finishedLanes = t, Pl(e, Qc, tl), hl(e, _t()), null;
	}
	function Sl(e, t) {
		var n = $;
		$ |= 1;
		try {
			return e(t);
		} finally {
			$ = n, $ === 0 && (el = _t() + 500, ea && ia());
		}
	}
	function Cl(e) {
		ol !== null && ol.tag === 0 && !($ & 6) && Il();
		var t = $;
		$ |= 1;
		var n = Bc.transition, r = z;
		try {
			if (Bc.transition = null, z = 1, e) return e();
		} finally {
			z = r, Bc.transition = n, $ = t, !($ & 6) && ia();
		}
	}
	function wl() {
		Wc = Gc.current, K(Gc);
	}
	function Tl(e, t) {
		e.finishedWork = null, e.finishedLanes = 0;
		var n = e.timeoutHandle;
		if (n !== -1 && (e.timeoutHandle = -1, Ci(n)), Hc !== null) for (n = Hc.return; n !== null;) {
			var r = n;
			switch (_a(r), r.tag) {
				case 1:
					r = r.type.childContextTypes, r != null && Ji();
					break;
				case 3:
					fo(), K(J), K(Wi), _o();
					break;
				case 5:
					mo(r);
					break;
				case 4:
					fo();
					break;
				case 13:
					K(X);
					break;
				case 19:
					K(X);
					break;
				case 10:
					Ha(r.type._context);
					break;
				case 22:
				case 23: wl();
			}
			n = n.return;
		}
		if (Vc = e, Hc = e = Yl(e.current, null), Uc = Wc = t, Kc = 0, qc = null, Xc = Yc = Jc = 0, Qc = Zc = null, Ka !== null) {
			for (t = 0; t < Ka.length; t++) if (n = Ka[t], r = n.interleaved, r !== null) {
				n.interleaved = null;
				var i = r.next, a = n.pending;
				if (a !== null) {
					var o = a.next;
					a.next = i, r.next = o;
				}
				n.pending = r;
			}
			Ka = null;
		}
		return e;
	}
	function El(e, t) {
		do {
			var n = Hc;
			try {
				if (Va(), vo.current = ds, Co) {
					for (var r = Z.memoizedState; r !== null;) {
						var i = r.queue;
						i !== null && (i.pending = null), r = r.next;
					}
					Co = !1;
				}
				if (bo = 0, So = xo = Z = null, wo = !1, To = 0, zc.current = null, n === null || n.return === null) {
					Kc = 1, qc = t, Hc = null;
					break;
				}
				a: {
					var o = e, s = n.return, c = n, l = t;
					if (t = Uc, c.flags |= 32768, typeof l == "object" && l && typeof l.then == "function") {
						var u = l, d = c, f = d.tag;
						if (!(d.mode & 1) && (f === 0 || f === 11 || f === 15)) {
							var p = d.alternate;
							p ? (d.updateQueue = p.updateQueue, d.memoizedState = p.memoizedState, d.lanes = p.lanes) : (d.updateQueue = null, d.memoizedState = null);
						}
						var m = ks(s);
						if (m !== null) {
							m.flags &= -257, As(m, s, c, o, t), m.mode & 1 && Os(o, u, t), t = m, l = u;
							var h = t.updateQueue;
							if (h === null) {
								var g = /* @__PURE__ */ new Set();
								g.add(l), t.updateQueue = g;
							} else h.add(l);
							break a;
						}
						if (!(t & 1)) {
							Os(o, u, t), Ol();
							break a;
						}
						l = Error(a(426));
					} else if (Y && c.mode & 1) {
						var _ = ks(s);
						if (_ !== null) {
							!(_.flags & 65536) && (_.flags |= 256), As(_, s, c, o, t), ka(Ss(l, c));
							break a;
						}
					}
					o = l = Ss(l, c), Kc !== 4 && (Kc = 2), Zc === null ? Zc = [o] : Zc.push(o), o = s;
					do {
						switch (o.tag) {
							case 3:
								o.flags |= 65536, t &= -t, o.lanes |= t;
								var v = Es(o, l, t);
								no(o, v);
								break a;
							case 1:
								c = l;
								var y = o.type, b = o.stateNode;
								if (!(o.flags & 128) && (typeof y.getDerivedStateFromError == "function" || b !== null && typeof b.componentDidCatch == "function" && (il === null || !il.has(b)))) {
									o.flags |= 65536, t &= -t, o.lanes |= t;
									var x = Ds(o, c, t);
									no(o, x);
									break a;
								}
						}
						o = o.return;
					} while (o !== null);
				}
				Nl(n);
			} catch (e) {
				t = e, Hc === n && n !== null && (Hc = n = n.return);
				continue;
			}
			break;
		} while (1);
	}
	function Dl() {
		var e = Rc.current;
		return Rc.current = ds, e === null ? ds : e;
	}
	function Ol() {
		(Kc === 0 || Kc === 3 || Kc === 2) && (Kc = 4), Vc === null || !(Jc & 268435455) && !(Yc & 268435455) || bl(Vc, Uc);
	}
	function kl(e, t) {
		var n = $;
		$ |= 2;
		var r = Dl();
		(Vc !== e || Uc !== t) && (tl = null, Tl(e, t));
		do
			try {
				Al();
				break;
			} catch (t) {
				El(e, t);
			}
		while (1);
		if (Va(), $ = n, Rc.current = r, Hc !== null) throw Error(a(261));
		return Vc = null, Uc = 0, Kc;
	}
	function Al() {
		for (; Hc !== null;) Ml(Hc);
	}
	function jl() {
		for (; Hc !== null && !ht();) Ml(Hc);
	}
	function Ml(e) {
		var t = Ul(e.alternate, e, Wc);
		e.memoizedProps = e.pendingProps, t === null ? Nl(e) : Hc = t, zc.current = null;
	}
	function Nl(e) {
		var t = e;
		do {
			var n = t.alternate;
			if (e = t.return, t.flags & 32768) {
				if (n = cc(n, t), n !== null) {
					n.flags &= 32767, Hc = n;
					return;
				}
				if (e !== null) e.flags |= 32768, e.subtreeFlags = 0, e.deletions = null;
				else {
					Kc = 6, Hc = null;
					return;
				}
			} else if (n = sc(n, t, Wc), n !== null) {
				Hc = n;
				return;
			}
			if (t = t.sibling, t !== null) {
				Hc = t;
				return;
			}
			Hc = t = e;
		} while (t !== null);
		Kc === 0 && (Kc = 5);
	}
	function Pl(e, t, n) {
		var r = z, i = Bc.transition;
		try {
			Bc.transition = null, z = 1, Fl(e, t, n, r);
		} finally {
			Bc.transition = i, z = r;
		}
		return null;
	}
	function Fl(e, t, n, r) {
		do
			Il();
		while (ol !== null);
		if ($ & 6) throw Error(a(327));
		n = e.finishedWork;
		var i = e.finishedLanes;
		if (n === null) return null;
		if (e.finishedWork = null, e.finishedLanes = 0, n === e.current) throw Error(a(177));
		e.callbackNode = null, e.callbackPriority = 0;
		var o = n.lanes | n.childLanes;
		if (Vt(e, o), e === Vc && (Hc = Vc = null, Uc = 0), !(n.subtreeFlags & 2064) && !(n.flags & 2064) || al || (al = !0, Wl(xt, function() {
			return Il(), null;
		})), o = !!(n.flags & 15990), n.subtreeFlags & 15990 || o) {
			o = Bc.transition, Bc.transition = null;
			var s = z;
			z = 1;
			var c = $;
			$ |= 4, zc.current = null, hc(e, n), Ac(n, e), Fr(bi), fn = !!yi, bi = yi = null, e.current = n, Mc(n, e, i), gt(), $ = c, z = s, Bc.transition = o;
		} else e.current = n;
		if (al && (al = !1, ol = e, sl = i), o = e.pendingLanes, o === 0 && (il = null), Et(n.stateNode, r), hl(e, _t()), t !== null) for (r = e.onRecoverableError, n = 0; n < t.length; n++) i = t[n], r(i.value, {
			componentStack: i.stack,
			digest: i.digest
		});
		if (nl) throw nl = !1, e = rl, rl = null, e;
		return sl & 1 && e.tag !== 0 && Il(), o = e.pendingLanes, o & 1 ? e === ll ? cl++ : (cl = 0, ll = e) : cl = 0, ia(), null;
	}
	function Il() {
		if (ol !== null) {
			var e = Ut(sl), t = Bc.transition, n = z;
			try {
				if (Bc.transition = null, z = 16 > e ? 16 : e, ol === null) var r = !1;
				else {
					if (e = ol, ol = null, sl = 0, $ & 6) throw Error(a(331));
					var i = $;
					for ($ |= 4, Q = e.current; Q !== null;) {
						var o = Q, s = o.child;
						if (Q.flags & 16) {
							var c = o.deletions;
							if (c !== null) {
								for (var l = 0; l < c.length; l++) {
									var u = c[l];
									for (Q = u; Q !== null;) {
										var d = Q;
										switch (d.tag) {
											case 0:
											case 11:
											case 15: gc(8, d, o);
										}
										var f = d.child;
										if (f !== null) f.return = d, Q = f;
										else for (; Q !== null;) {
											d = Q;
											var p = d.sibling, m = d.return;
											if (yc(d), d === u) {
												Q = null;
												break;
											}
											if (p !== null) {
												p.return = m, Q = p;
												break;
											}
											Q = m;
										}
									}
								}
								var h = o.alternate;
								if (h !== null) {
									var g = h.child;
									if (g !== null) {
										h.child = null;
										do {
											var _ = g.sibling;
											g.sibling = null, g = _;
										} while (g !== null);
									}
								}
								Q = o;
							}
						}
						if (o.subtreeFlags & 2064 && s !== null) s.return = o, Q = s;
						else b: for (; Q !== null;) {
							if (o = Q, o.flags & 2048) switch (o.tag) {
								case 0:
								case 11:
								case 15: gc(9, o, o.return);
							}
							var v = o.sibling;
							if (v !== null) {
								v.return = o.return, Q = v;
								break b;
							}
							Q = o.return;
						}
					}
					var y = e.current;
					for (Q = y; Q !== null;) {
						s = Q;
						var b = s.child;
						if (s.subtreeFlags & 2064 && b !== null) b.return = s, Q = b;
						else b: for (s = y; Q !== null;) {
							if (c = Q, c.flags & 2048) try {
								switch (c.tag) {
									case 0:
									case 11:
									case 15: _c(9, c);
								}
							} catch (e) {
								Rl(c, c.return, e);
							}
							if (c === s) {
								Q = null;
								break b;
							}
							var x = c.sibling;
							if (x !== null) {
								x.return = c.return, Q = x;
								break b;
							}
							Q = c.return;
						}
					}
					if ($ = i, ia(), Tt && typeof Tt.onPostCommitFiberRoot == "function") try {
						Tt.onPostCommitFiberRoot(wt, e);
					} catch {}
					r = !0;
				}
				return r;
			} finally {
				z = n, Bc.transition = t;
			}
		}
		return !1;
	}
	function Ll(e, t, n) {
		t = Ss(n, t), t = Es(e, t, 1), e = eo(e, t, 1), t = fl(), e !== null && (Bt(e, 1, t), hl(e, t));
	}
	function Rl(e, t, n) {
		if (e.tag === 3) Ll(e, e, n);
		else for (; t !== null;) {
			if (t.tag === 3) {
				Ll(t, e, n);
				break;
			}
			if (t.tag === 1) {
				var r = t.stateNode;
				if (typeof t.type.getDerivedStateFromError == "function" || typeof r.componentDidCatch == "function" && (il === null || !il.has(r))) {
					e = Ss(n, e), e = Ds(t, e, 1), t = eo(t, e, 1), e = fl(), t !== null && (Bt(t, 1, e), hl(t, e));
					break;
				}
			}
			t = t.return;
		}
	}
	function zl(e, t, n) {
		var r = e.pingCache;
		r !== null && r.delete(t), t = fl(), e.pingedLanes |= e.suspendedLanes & n, Vc === e && (Uc & n) === n && (Kc === 4 || Kc === 3 && (Uc & 130023424) === Uc && 500 > _t() - $c ? Tl(e, 0) : Xc |= n), hl(e, t);
	}
	function Bl(e, t) {
		t === 0 && (e.mode & 1 ? (t = Mt, Mt <<= 1, !(Mt & 130023424) && (Mt = 4194304)) : t = 1);
		var n = fl();
		e = Ya(e, t), e !== null && (Bt(e, t, n), hl(e, n));
	}
	function Vl(e) {
		var t = e.memoizedState, n = 0;
		t !== null && (n = t.retryLane), Bl(e, n);
	}
	function Hl(e, t) {
		var n = 0;
		switch (e.tag) {
			case 13:
				var r = e.stateNode, i = e.memoizedState;
				i !== null && (n = i.retryLane);
				break;
			case 19:
				r = e.stateNode;
				break;
			default: throw Error(a(314));
		}
		r !== null && r.delete(t), Bl(e, n);
	}
	var Ul = function(e, t, n) {
		if (e !== null) {
			if (e.memoizedProps !== t.pendingProps || J.current) Ms = !0;
			else {
				if ((e.lanes & n) === 0 && !(t.flags & 128)) return Ms = !1, tc(e, t, n);
				Ms = !!(e.flags & 131072);
			}
		} else Ms = !1, Y && t.flags & 1048576 && ha(t, ca, t.index);
		switch (t.lanes = 0, t.tag) {
			case 2:
				var r = t.type;
				$s(e, t), e = t.pendingProps;
				var i = Ki(t, Wi.current);
				Wa(t, n), i = ko(null, t, r, e, i, n);
				var o = Ao();
				return t.flags |= 1, typeof i == "object" && i && typeof i.render == "function" && i.$$typeof === void 0 ? (t.tag = 1, t.memoizedState = null, t.updateQueue = null, qi(r) ? (o = !0, Zi(t)) : o = !1, t.memoizedState = i.state !== null && i.state !== void 0 ? i.state : null, Za(t), i.updater = _s, t.stateNode = i, i._reactInternals = t, xs(t, r, e, n), t = Vs(null, t, r, !0, o, n)) : (t.tag = 0, Y && o && ga(t), Ns(null, t, i, n), t = t.child), t;
			case 16:
				r = t.elementType;
				a: {
					switch ($s(e, t), e = t.pendingProps, i = r._init, r = i(r._payload), t.type = r, i = t.tag = Jl(r), e = hs(r, e), i) {
						case 0:
							t = zs(null, t, r, e, n);
							break a;
						case 1:
							t = Bs(null, t, r, e, n);
							break a;
						case 11:
							t = Ps(null, t, r, e, n);
							break a;
						case 14:
							t = Fs(null, t, r, hs(r.type, e), n);
							break a;
					}
					throw Error(a(306, r, ""));
				}
				return t;
			case 0: return r = t.type, i = t.pendingProps, i = t.elementType === r ? i : hs(r, i), zs(e, t, r, i, n);
			case 1: return r = t.type, i = t.pendingProps, i = t.elementType === r ? i : hs(r, i), Bs(e, t, r, i, n);
			case 3:
				a: {
					if (Hs(t), e === null) throw Error(a(387));
					r = t.pendingProps, o = t.memoizedState, i = o.element, Qa(e, t), ro(t, r, null, n);
					var s = t.memoizedState;
					if (r = s.element, o.isDehydrated) {
						if (o = {
							element: r,
							isDehydrated: !1,
							cache: s.cache,
							pendingSuspenseBoundaries: s.pendingSuspenseBoundaries,
							transitions: s.transitions
						}, t.updateQueue.baseState = o, t.memoizedState = o, t.flags & 256) {
							i = Ss(Error(a(423)), t), t = Us(e, t, r, n, i);
							break a;
						}
						if (r !== i) {
							i = Ss(Error(a(424)), t), t = Us(e, t, r, n, i);
							break a;
						}
						for (ya = Oi(t.stateNode.containerInfo.firstChild), va = t, Y = !0, ba = null, n = Ia(t, null, r, n), t.child = n; n;) n.flags = n.flags & -3 | 4096, n = n.sibling;
					} else {
						if (Oa(), r === i) {
							t = ec(e, t, n);
							break a;
						}
						Ns(e, t, r, n);
					}
					t = t.child;
				}
				return t;
			case 5: return po(t), e === null && wa(t), r = t.type, i = t.pendingProps, o = e === null ? null : e.memoizedProps, s = i.children, xi(r, i) ? s = null : o !== null && xi(r, o) && (t.flags |= 32), Rs(e, t), Ns(e, t, s, n), t.child;
			case 6: return e === null && wa(t), null;
			case 13: return Ks(e, t, n);
			case 4: return uo(t, t.stateNode.containerInfo), r = t.pendingProps, e === null ? t.child = Fa(t, null, r, n) : Ns(e, t, r, n), t.child;
			case 11: return r = t.type, i = t.pendingProps, i = t.elementType === r ? i : hs(r, i), Ps(e, t, r, i, n);
			case 7: return Ns(e, t, t.pendingProps, n), t.child;
			case 8: return Ns(e, t, t.pendingProps.children, n), t.child;
			case 12: return Ns(e, t, t.pendingProps.children, n), t.child;
			case 10:
				a: {
					if (r = t.type._context, i = t.pendingProps, o = t.memoizedProps, s = i.value, q(La, r._currentValue), r._currentValue = s, o !== null) {
						if (Or(o.value, s)) {
							if (o.children === i.children && !J.current) {
								t = ec(e, t, n);
								break a;
							}
						} else for (o = t.child, o !== null && (o.return = t); o !== null;) {
							var c = o.dependencies;
							if (c !== null) {
								s = o.child;
								for (var l = c.firstContext; l !== null;) {
									if (l.context === r) {
										if (o.tag === 1) {
											l = $a(-1, n & -n), l.tag = 2;
											var u = o.updateQueue;
											if (u !== null) {
												u = u.shared;
												var d = u.pending;
												d === null ? l.next = l : (l.next = d.next, d.next = l), u.pending = l;
											}
										}
										o.lanes |= n, l = o.alternate, l !== null && (l.lanes |= n), Ua(o.return, n, t), c.lanes |= n;
										break;
									}
									l = l.next;
								}
							} else if (o.tag === 10) s = o.type === t.type ? null : o.child;
							else if (o.tag === 18) {
								if (s = o.return, s === null) throw Error(a(341));
								s.lanes |= n, c = s.alternate, c !== null && (c.lanes |= n), Ua(s, n, t), s = o.sibling;
							} else s = o.child;
							if (s !== null) s.return = o;
							else for (s = o; s !== null;) {
								if (s === t) {
									s = null;
									break;
								}
								if (o = s.sibling, o !== null) {
									o.return = s.return, s = o;
									break;
								}
								s = s.return;
							}
							o = s;
						}
					}
					Ns(e, t, i.children, n), t = t.child;
				}
				return t;
			case 9: return i = t.type, r = t.pendingProps.children, Wa(t, n), i = Ga(i), r = r(i), t.flags |= 1, Ns(e, t, r, n), t.child;
			case 14: return r = t.type, i = hs(r, t.pendingProps), i = hs(r.type, i), Fs(e, t, r, i, n);
			case 15: return Is(e, t, t.type, t.pendingProps, n);
			case 17: return r = t.type, i = t.pendingProps, i = t.elementType === r ? i : hs(r, i), $s(e, t), t.tag = 1, qi(r) ? (e = !0, Zi(t)) : e = !1, Wa(t, n), ys(t, r, i), xs(t, r, i, n), Vs(null, t, r, !0, e, n);
			case 19: return Qs(e, t, n);
			case 22: return Ls(e, t, n);
		}
		throw Error(a(156, t.tag));
	};
	function Wl(e, t) {
		return pt(e, t);
	}
	function Gl(e, t, n, r) {
		this.tag = e, this.key = n, this.sibling = this.child = this.return = this.stateNode = this.type = this.elementType = null, this.index = 0, this.ref = null, this.pendingProps = t, this.dependencies = this.memoizedState = this.updateQueue = this.memoizedProps = null, this.mode = r, this.subtreeFlags = this.flags = 0, this.deletions = null, this.childLanes = this.lanes = 0, this.alternate = null;
	}
	function Kl(e, t, n, r) {
		return new Gl(e, t, n, r);
	}
	function ql(e) {
		return e = e.prototype, !(!e || !e.isReactComponent);
	}
	function Jl(e) {
		if (typeof e == "function") return +!!ql(e);
		if (e != null) {
			if (e = e.$$typeof, e === ee) return 11;
			if (e === M) return 14;
		}
		return 2;
	}
	function Yl(e, t) {
		var n = e.alternate;
		return n === null ? (n = Kl(e.tag, t, e.key, e.mode), n.elementType = e.elementType, n.type = e.type, n.stateNode = e.stateNode, n.alternate = e, e.alternate = n) : (n.pendingProps = t, n.type = e.type, n.flags = 0, n.subtreeFlags = 0, n.deletions = null), n.flags = e.flags & 14680064, n.childLanes = e.childLanes, n.lanes = e.lanes, n.child = e.child, n.memoizedProps = e.memoizedProps, n.memoizedState = e.memoizedState, n.updateQueue = e.updateQueue, t = e.dependencies, n.dependencies = t === null ? null : {
			lanes: t.lanes,
			firstContext: t.firstContext
		}, n.sibling = e.sibling, n.index = e.index, n.ref = e.ref, n;
	}
	function Xl(e, t, n, r, i, o) {
		var s = 2;
		if (r = e, typeof e == "function") ql(e) && (s = 1);
		else if (typeof e == "string") s = 5;
		else a: switch (e) {
			case E: return Zl(n.children, i, o, t);
			case D:
				s = 8, i |= 8;
				break;
			case O: return e = Kl(12, n, t, i | 2), e.elementType = O, e.lanes = o, e;
			case j: return e = Kl(13, n, t, i), e.elementType = j, e.lanes = o, e;
			case te: return e = Kl(19, n, t, i), e.elementType = te, e.lanes = o, e;
			case ne: return Ql(n, i, o, t);
			default:
				if (typeof e == "object" && e) switch (e.$$typeof) {
					case k:
						s = 10;
						break a;
					case A:
						s = 9;
						break a;
					case ee:
						s = 11;
						break a;
					case M:
						s = 14;
						break a;
					case N:
						s = 16, r = null;
						break a;
				}
				throw Error(a(130, e == null ? e : typeof e, ""));
		}
		return t = Kl(s, n, t, i), t.elementType = e, t.type = r, t.lanes = o, t;
	}
	function Zl(e, t, n, r) {
		return e = Kl(7, e, r, t), e.lanes = n, e;
	}
	function Ql(e, t, n, r) {
		return e = Kl(22, e, r, t), e.elementType = ne, e.lanes = n, e.stateNode = { isHidden: !1 }, e;
	}
	function $l(e, t, n) {
		return e = Kl(6, e, null, t), e.lanes = n, e;
	}
	function eu(e, t, n) {
		return t = Kl(4, e.children === null ? [] : e.children, e.key, t), t.lanes = n, t.stateNode = {
			containerInfo: e.containerInfo,
			pendingChildren: null,
			implementation: e.implementation
		}, t;
	}
	function tu(e, t, n, r, i) {
		this.tag = t, this.containerInfo = e, this.finishedWork = this.pingCache = this.current = this.pendingChildren = null, this.timeoutHandle = -1, this.callbackNode = this.pendingContext = this.context = null, this.callbackPriority = 0, this.eventTimes = zt(0), this.expirationTimes = zt(-1), this.entangledLanes = this.finishedLanes = this.mutableReadLanes = this.expiredLanes = this.pingedLanes = this.suspendedLanes = this.pendingLanes = 0, this.entanglements = zt(0), this.identifierPrefix = r, this.onRecoverableError = i, this.mutableSourceEagerHydrationData = null;
	}
	function nu(e, t, n, r, i, a, o, s, c) {
		return e = new tu(e, t, n, s, c), t === 1 ? (t = 1, !0 === a && (t |= 8)) : t = 0, a = Kl(3, null, null, t), e.current = a, a.stateNode = e, a.memoizedState = {
			element: r,
			isDehydrated: n,
			cache: null,
			transitions: null,
			pendingSuspenseBoundaries: null
		}, Za(a), e;
	}
	function ru(e, t, n) {
		var r = 3 < arguments.length && arguments[3] !== void 0 ? arguments[3] : null;
		return {
			$$typeof: T,
			key: r == null ? null : "" + r,
			children: e,
			containerInfo: t,
			implementation: n
		};
	}
	function iu(e) {
		if (!e) return Ui;
		e = e._reactInternals;
		a: {
			if (R(e) !== e || e.tag !== 1) throw Error(a(170));
			var t = e;
			do {
				switch (t.tag) {
					case 3:
						t = t.stateNode.context;
						break a;
					case 1: if (qi(t.type)) {
						t = t.stateNode.__reactInternalMemoizedMergedChildContext;
						break a;
					}
				}
				t = t.return;
			} while (t !== null);
			throw Error(a(171));
		}
		if (e.tag === 1) {
			var n = e.type;
			if (qi(n)) return Xi(e, n, t);
		}
		return t;
	}
	function au(e, t, n, r, i, a, o, s, c) {
		return e = nu(n, r, !0, e, i, a, o, s, c), e.context = iu(null), n = e.current, r = fl(), i = pl(n), a = $a(r, i), a.callback = t ?? null, eo(n, a, i), e.current.lanes = i, Bt(e, i, r), hl(e, r), e;
	}
	function ou(e, t, n, r) {
		var i = t.current, a = fl(), o = pl(i);
		return n = iu(n), t.context === null ? t.context = n : t.pendingContext = n, t = $a(a, o), t.payload = { element: e }, r = r === void 0 ? null : r, r !== null && (t.callback = r), e = eo(i, t, o), e !== null && (ml(e, i, o, a), to(e, i, o)), o;
	}
	function su(e) {
		if (e = e.current, !e.child) return null;
		switch (e.child.tag) {
			case 5: return e.child.stateNode;
			default: return e.child.stateNode;
		}
	}
	function cu(e, t) {
		if (e = e.memoizedState, e !== null && e.dehydrated !== null) {
			var n = e.retryLane;
			e.retryLane = n !== 0 && n < t ? n : t;
		}
	}
	function lu(e, t) {
		cu(e, t), (e = e.alternate) && cu(e, t);
	}
	function uu() {
		return null;
	}
	var du = typeof reportError == "function" ? reportError : function(e) {
		console.error(e);
	};
	function fu(e) {
		this._internalRoot = e;
	}
	pu.prototype.render = fu.prototype.render = function(e) {
		var t = this._internalRoot;
		if (t === null) throw Error(a(409));
		ou(e, t, null, null);
	}, pu.prototype.unmount = fu.prototype.unmount = function() {
		var e = this._internalRoot;
		if (e !== null) {
			this._internalRoot = null;
			var t = e.containerInfo;
			Cl(function() {
				ou(null, e, null, null);
			}), t[Mi] = null;
		}
	};
	function pu(e) {
		this._internalRoot = e;
	}
	pu.prototype.unstable_scheduleHydration = function(e) {
		if (e) {
			var t = qt();
			e = {
				blockedOn: null,
				target: e,
				priority: t
			};
			for (var n = 0; n < en.length && t !== 0 && t < en[n].priority; n++);
			en.splice(n, 0, e), n === 0 && an(e);
		}
	};
	function mu(e) {
		return !(!e || e.nodeType !== 1 && e.nodeType !== 9 && e.nodeType !== 11);
	}
	function hu(e) {
		return !(!e || e.nodeType !== 1 && e.nodeType !== 9 && e.nodeType !== 11 && (e.nodeType !== 8 || e.nodeValue !== " react-mount-point-unstable "));
	}
	function gu() {}
	function _u(e, t, n, r, i) {
		if (i) {
			if (typeof r == "function") {
				var a = r;
				r = function() {
					var e = su(o);
					a.call(e);
				};
			}
			var o = au(t, r, e, 0, null, !1, !1, "", gu);
			return e._reactRootContainer = o, e[Mi] = o.current, si(e.nodeType === 8 ? e.parentNode : e), Cl(), o;
		}
		for (; i = e.lastChild;) e.removeChild(i);
		if (typeof r == "function") {
			var s = r;
			r = function() {
				var e = su(c);
				s.call(e);
			};
		}
		var c = nu(e, 0, !1, null, null, !1, !1, "", gu);
		return e._reactRootContainer = c, e[Mi] = c.current, si(e.nodeType === 8 ? e.parentNode : e), Cl(function() {
			ou(t, c, n, r);
		}), c;
	}
	function vu(e, t, n, r, i) {
		var a = n._reactRootContainer;
		if (a) {
			var o = a;
			if (typeof i == "function") {
				var s = i;
				i = function() {
					var e = su(o);
					s.call(e);
				};
			}
			ou(t, o, e, i);
		} else o = _u(n, t, e, i, r);
		return su(o);
	}
	Wt = function(e) {
		switch (e.tag) {
			case 3:
				var t = e.stateNode;
				if (t.current.memoizedState.isDehydrated) {
					var n = Nt(t.pendingLanes);
					n !== 0 && (Ht(t, n | 1), hl(t, _t()), !($ & 6) && (el = _t() + 500, ia()));
				}
				break;
			case 13: Cl(function() {
				var t = Ya(e, 1);
				t !== null && ml(t, e, 1, fl());
			}), lu(e, 1);
		}
	}, Gt = function(e) {
		if (e.tag === 13) {
			var t = Ya(e, 134217728);
			t !== null && ml(t, e, 134217728, fl()), lu(e, 134217728);
		}
	}, Kt = function(e) {
		if (e.tag === 13) {
			var t = pl(e), n = Ya(e, t);
			n !== null && ml(n, e, t, fl()), lu(e, t);
		}
	}, qt = function() {
		return z;
	}, B = function(e, t) {
		var n = z;
		try {
			return z = e, t();
		} finally {
			z = n;
		}
	}, Ve = function(e, t, n) {
		switch (t) {
			case "input":
				if (ve(e, n), t = n.name, n.type === "radio" && t != null) {
					for (n = e; n.parentNode;) n = n.parentNode;
					for (n = n.querySelectorAll("input[name=" + JSON.stringify("" + t) + "][type=\"radio\"]"), t = 0; t < n.length; t++) {
						var r = n[t];
						if (r !== e && r.form === e.form) {
							var i = zi(r);
							if (!i) throw Error(a(90));
							me(r), ve(r, i);
						}
					}
				}
				break;
			case "textarea":
				Te(e, n);
				break;
			case "select": t = n.value, t != null && Se(e, !!n.multiple, t, !1);
		}
	}, qe = Sl, Je = Cl;
	var yu = {
		usingClientEntryPoint: !1,
		Events: [
			Li,
			Ri,
			zi,
			Ge,
			Ke,
			Sl
		]
	}, bu = {
		findFiberByHostInstance: Ii,
		bundleType: 0,
		version: "18.3.1",
		rendererPackageName: "react-dom"
	}, xu = {
		bundleType: bu.bundleType,
		version: bu.version,
		rendererPackageName: bu.rendererPackageName,
		rendererConfig: bu.rendererConfig,
		overrideHookState: null,
		overrideHookStateDeletePath: null,
		overrideHookStateRenamePath: null,
		overrideProps: null,
		overridePropsDeletePath: null,
		overridePropsRenamePath: null,
		setErrorHandler: null,
		setSuspenseHandler: null,
		scheduleUpdate: null,
		currentDispatcherRef: C.ReactCurrentDispatcher,
		findHostInstanceByFiber: function(e) {
			return e = dt(e), e === null ? null : e.stateNode;
		},
		findFiberByHostInstance: bu.findFiberByHostInstance || uu,
		findHostInstancesForRefresh: null,
		scheduleRefresh: null,
		scheduleRoot: null,
		setRefreshHandler: null,
		getCurrentFiber: null,
		reconcilerVersion: "18.3.1-next-f1338f8080-20240426"
	};
	if (typeof __REACT_DEVTOOLS_GLOBAL_HOOK__ < "u") {
		var Su = __REACT_DEVTOOLS_GLOBAL_HOOK__;
		if (!Su.isDisabled && Su.supportsFiber) try {
			wt = Su.inject(xu), Tt = Su;
		} catch {}
	}
	e.__SECRET_INTERNALS_DO_NOT_USE_OR_YOU_WILL_BE_FIRED = yu, e.createPortal = function(e, t) {
		var n = 2 < arguments.length && arguments[2] !== void 0 ? arguments[2] : null;
		if (!mu(t)) throw Error(a(200));
		return ru(e, t, null, n);
	}, e.createRoot = function(e, t) {
		if (!mu(e)) throw Error(a(299));
		var n = !1, r = "", i = du;
		return t != null && (!0 === t.unstable_strictMode && (n = !0), t.identifierPrefix !== void 0 && (r = t.identifierPrefix), t.onRecoverableError !== void 0 && (i = t.onRecoverableError)), t = nu(e, 1, !1, null, null, n, !1, r, i), e[Mi] = t.current, si(e.nodeType === 8 ? e.parentNode : e), new fu(t);
	}, e.findDOMNode = function(e) {
		if (e == null) return null;
		if (e.nodeType === 1) return e;
		var t = e._reactInternals;
		if (t === void 0) throw typeof e.render == "function" ? Error(a(188)) : (e = Object.keys(e).join(","), Error(a(268, e)));
		return e = dt(t), e = e === null ? null : e.stateNode, e;
	}, e.flushSync = function(e) {
		return Cl(e);
	}, e.hydrate = function(e, t, n) {
		if (!hu(t)) throw Error(a(200));
		return vu(null, e, t, !0, n);
	}, e.hydrateRoot = function(e, t, n) {
		if (!mu(e)) throw Error(a(405));
		var r = n != null && n.hydratedSources || null, i = !1, o = "", s = du;
		if (n != null && (!0 === n.unstable_strictMode && (i = !0), n.identifierPrefix !== void 0 && (o = n.identifierPrefix), n.onRecoverableError !== void 0 && (s = n.onRecoverableError)), t = au(t, null, e, 1, n ?? null, i, !1, o, s), e[Mi] = t.current, si(e), r) for (e = 0; e < r.length; e++) n = r[e], i = n._getVersion, i = i(n._source), t.mutableSourceEagerHydrationData == null ? t.mutableSourceEagerHydrationData = [n, i] : t.mutableSourceEagerHydrationData.push(n, i);
		return new pu(t);
	}, e.render = function(e, t, n) {
		if (!hu(t)) throw Error(a(200));
		return vu(null, e, t, !1, n);
	}, e.unmountComponentAtNode = function(e) {
		if (!hu(e)) throw Error(a(40));
		return e._reactRootContainer ? (Cl(function() {
			vu(null, null, e, !1, function() {
				e._reactRootContainer = null, e[Mi] = null;
			});
		}), !0) : !1;
	}, e.unstable_batchedUpdates = Sl, e.unstable_renderSubtreeIntoContainer = function(e, t, n, r) {
		if (!hu(n)) throw Error(a(200));
		if (e == null || e._reactInternals === void 0) throw Error(a(38));
		return vu(e, t, n, !1, r);
	}, e.version = "18.3.1-next-f1338f8080-20240426";
})), o = /* @__PURE__ */ e(((e, t) => {
	function n() {
		if (!(typeof __REACT_DEVTOOLS_GLOBAL_HOOK__ > "u" || typeof __REACT_DEVTOOLS_GLOBAL_HOOK__.checkDCE != "function")) try {
			__REACT_DEVTOOLS_GLOBAL_HOOK__.checkDCE(n);
		} catch (e) {
			console.error(e);
		}
	}
	n(), t.exports = a();
})), s = /* @__PURE__ */ e(((e) => {
	var t = o();
	e.createRoot = t.createRoot, e.hydrateRoot = t.hydrateRoot;
})), c = n(), l = s(), u = [
	"Current",
	"Expired",
	"Replaced",
	"Revoked",
	"Unknown"
], d = [
	"PERSONAL",
	"WORK",
	"ALTERNATE"
], f = [
	"MOBILE",
	"HOME",
	"OFFICE"
], p = ["RESIDENTIAL_ADDRESS", "MAILING_ADDRESS"], m = ["Yes", "No"], h = [
	"UPLOADED_CELLS",
	"PROJECTED",
	"NOT_KEPT",
	"NOT_CORRECTABLE"
], g = [
	"UPLOADED",
	"DRAFT",
	"NONE"
], _ = [
	"REQUIRED",
	"INVALID_DATE",
	"INVALID_COUNTRY_CODE",
	"INVALID_NATIONALITIES",
	"NOT_AN_OPTION",
	"INVALID_EMAIL",
	"INVALID_CALLING_CODE",
	"INVALID_MOBILE_NUMBER",
	"INVALID_YES_NO",
	"DATE_ORDER",
	"UNKNOWN_DOCUMENT_TYPE"
], v = /* @__PURE__ */ "fullLegalName.dateOfBirth.nationalities.countryOfResidence.documentType.documentNumber.issuingCountry.issueDate.expiryDate.documentStatus.emailAddress.emailType.emailPreferred.emailVerified.countryCallingCode.mobileNumber.phoneType.mobilePreferred.mobileVerified.addressType.addressLine1.addressLine2.building.unit.city.stateProvince.postalCode.countryCode.effectiveFrom.effectiveTo".split("."), y = [
	"NEEDS_FIX",
	"INVESTIGATE",
	"AWAITING_REVIEW"
], b = [
	"UNANSWERED_CONFLICT",
	"FIELD_ISSUES",
	"INVESTIGATE_STATE"
], x = class extends Error {
	path;
	constructor(e) {
		super(`Invalid API response at ${e}`), this.name = "ApiContractViolation", this.path = e;
	}
}, S = /* @__PURE__ */ new Set([
	"RECEIVED",
	"VALIDATING",
	"VALIDATION_FAILED",
	"READY",
	"PROCESSING",
	"COMPLETED",
	"COMPLETED_WITH_ERRORS",
	"FAILED",
	"CANCELLED"
]), C = /* @__PURE__ */ new Set([
	"PENDING",
	"SUCCEEDED",
	"FAILED",
	"SKIPPED"
]), w = /* @__PURE__ */ new Set([
	"OPEN",
	"VALIDATING",
	"REJECTED",
	"ACCEPTED",
	"PROCESSING",
	"PARTIAL",
	"COMPLETE",
	"FAILED",
	"CANCELLED"
]), T = /* @__PURE__ */ new Set([
	"READY",
	"CLAIMED",
	"RETRY_WAIT",
	"WAITING",
	"COMPLETE",
	"PARTIAL",
	"FAILED",
	"REJECTED",
	"CANCELLED"
]), E = /* @__PURE__ */ new Set([
	"NEEDS_FIX",
	"INVESTIGATE",
	"AWAITING_REVIEW"
]), D = /* @__PURE__ */ new Set([
	"PENDING",
	"SENT",
	"RESOLVED",
	"NEEDS_FIX",
	"AWAITING_REVIEW",
	"INVESTIGATE",
	"DISMISSED"
]), O = /* @__PURE__ */ new Set([
	"BULK_JOB_CREATED",
	"CORRECTION_SUBMITTED",
	"BULK_JOB_FINISHED",
	"RECORD_DISMISSED",
	"RECORD_RESTORED"
]), k = /* @__PURE__ */ new Set(["JOB", "DATA_CHANGE"]), A = /* @__PURE__ */ new Set(["INFO", "WARNING"]), ee = /* @__PURE__ */ new Set([
	"SUCCEEDED",
	"FAILED",
	"CANCELLED"
]), j = /* @__PURE__ */ new Set([
	"eventId",
	"eventType",
	"category",
	"severity",
	"outcome",
	"occurredAt",
	"actorId",
	"jobId",
	"rowNumber",
	"correctedFromJobId",
	"jobStatus",
	"recordCount",
	"originatingSystem",
	"recordStateBefore",
	"recordStateAfter"
]), te = /* @__PURE__ */ new Set([
	"jobId",
	"correctionJobs",
	"recordsSentToCorrection",
	"recordsDeleted"
]), M = /* @__PURE__ */ new Set([
	"jobId",
	"status",
	"submittedAt",
	"completedAt",
	"recordCount"
]), N = /* @__PURE__ */ new Set([
	"IDENTITY",
	"IDENTIFICATION_DOCUMENT",
	"EMAIL",
	"MOBILE",
	"ADDRESS"
]), ne = /* @__PURE__ */ new Set(["UPLOAD", "ON_RECORD"]), re = /* @__PURE__ */ new Set(["CREATED", "UPDATED"]), ie = /* @__PURE__ */ new Set(["csv", "xlsx"]), P = new Set(h), ae = new Set(g), oe = new Set(_), se = new Set(v), ce = new Set(y), le = new Set(b), ue = /* @__PURE__ */ new Set(["items"]), de = /* @__PURE__ */ new Set([
	"rowNumber",
	"displayName",
	"state",
	"summary",
	"holdReasons",
	"defaultSelected"
]), fe = /* @__PURE__ */ new Set([
	"changed",
	"cleared",
	"added"
]), pe = /* @__PURE__ */ new Set([
	"jobId",
	"correctedFromJobId",
	"rowCount",
	"submittedAt"
]);
function F(e) {
	throw new x(e);
}
function I(e, t) {
	return typeof e != "object" || !e || Array.isArray(e) ? F(t) : e;
}
function me(e, t, n) {
	let r = Object.keys(e);
	(r.length !== t.size || r.some((e) => !t.has(e))) && F(n);
}
function L(e, t) {
	return typeof e == "string" ? e : F(t);
}
function he(e, t) {
	return typeof e == "boolean" ? e : F(t);
}
function ge(e, t) {
	return typeof e != "number" || !Number.isSafeInteger(e) || e < 0 ? F(t) : e;
}
function _e(e, t) {
	let n = ge(e, t);
	return n < 1 ? F(t) : n;
}
function ve(e, t) {
	return e === null ? null : ge(e, t);
}
function ye(e, t, n) {
	return typeof e != "string" || !t.has(e) ? F(n) : e;
}
function be(e, t) {
	return e === null ? null : L(e, t);
}
function xe(e, t) {
	let n = L(e, t), r = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})(?:\.(\d+))?Z$/.exec(n);
	if (r === null || Number.isNaN(Date.parse(n))) return F(t);
	let i = new Date(n), a = Number((r[7] ?? "").slice(0, 3).padEnd(3, "0"));
	return i.getUTCFullYear() !== Number(r[1]) || i.getUTCMonth() + 1 !== Number(r[2]) || i.getUTCDate() !== Number(r[3]) || i.getUTCHours() !== Number(r[4]) || i.getUTCMinutes() !== Number(r[5]) || i.getUTCSeconds() !== Number(r[6]) || i.getUTCMilliseconds() !== a ? F(t) : n;
}
function Se(e, t) {
	let n = I(e, t), r = I(n.delivery, `${t}.delivery`);
	return {
		total: ge(n.total, `${t}.total`),
		pending: ve(n.pending, `${t}.pending`),
		succeeded: ve(n.succeeded, `${t}.succeeded`),
		failed: ve(n.failed, `${t}.failed`),
		skipped: ve(n.skipped, `${t}.skipped`),
		delivery: {
			pending: ve(r.pending, `${t}.delivery.pending`),
			sent: ve(r.sent, `${t}.delivery.sent`),
			resolved: ve(r.resolved, `${t}.delivery.resolved`),
			needsFix: ve(r.needsFix, `${t}.delivery.needsFix`),
			awaitingReview: ve(r.awaitingReview, `${t}.delivery.awaitingReview`),
			investigate: ve(r.investigate, `${t}.delivery.investigate`)
		}
	};
}
function Ce(e, t) {
	if (e === null) return null;
	let n = I(e, t);
	return {
		uploadState: n.uploadState === null ? null : ye(n.uploadState, w, `${t}.uploadState`),
		deliveryState: ye(n.deliveryState, T, `${t}.deliveryState`),
		failureCode: be(n.failureCode, `${t}.failureCode`)
	};
}
function we(e, t) {
	let n = I(e, t);
	return {
		format: ye(n.format, ie, `${t}.format`),
		maxBytes: _e(n.maxBytes, `${t}.maxBytes`),
		maxRows: _e(n.maxRows, `${t}.maxRows`)
	};
}
function Te(e, t) {
	return ye(e, S, t);
}
function Ee(e, t) {
	return ye(e, C, t);
}
function De(e, t) {
	return ye(e, D, t);
}
function Oe(e, t) {
	let n = L(e, t);
	return n.trim().length === 0 ? F(t) : D.has(n) ? n : "UNKNOWN";
}
function ke(e, t) {
	return ye(e, N, t);
}
function Ae(e, t) {
	let n = I(e, t);
	return Array.isArray(n.items) || F(`${t}.items`), n;
}
function je(e, t) {
	return {
		page: _e(e.page, `${t}.page`),
		pageSize: _e(e.pageSize, `${t}.pageSize`),
		total: ge(e.total, `${t}.total`)
	};
}
function Me(e, t) {
	let n = I(e, t);
	return {
		jobId: L(n.jobId, `${t}.jobId`),
		fileName: L(n.fileName, `${t}.fileName`),
		submittedBy: L(n.submittedBy, `${t}.submittedBy`),
		submittedAt: xe(n.submittedAt, `${t}.submittedAt`),
		completedAt: n.completedAt === null ? null : xe(n.completedAt, `${t}.completedAt`),
		status: Te(n.status, `${t}.status`),
		counts: Se(n.counts, `${t}.counts`)
	};
}
function Ne(e, t) {
	let n = I(e, t);
	return me(n, j, t), {
		eventId: L(n.eventId, `${t}.eventId`),
		eventType: ye(n.eventType, O, `${t}.eventType`),
		category: ye(n.category, k, `${t}.category`),
		severity: ye(n.severity, A, `${t}.severity`),
		outcome: ye(n.outcome, ee, `${t}.outcome`),
		occurredAt: xe(n.occurredAt, `${t}.occurredAt`),
		actorId: L(n.actorId, `${t}.actorId`),
		jobId: L(n.jobId, `${t}.jobId`),
		rowNumber: n.rowNumber === null ? null : _e(n.rowNumber, `${t}.rowNumber`),
		correctedFromJobId: be(n.correctedFromJobId, `${t}.correctedFromJobId`),
		jobStatus: n.jobStatus === null ? null : Te(n.jobStatus, `${t}.jobStatus`),
		recordCount: ve(n.recordCount, `${t}.recordCount`),
		originatingSystem: be(n.originatingSystem, `${t}.originatingSystem`),
		recordStateBefore: n.recordStateBefore === null ? null : De(n.recordStateBefore, `${t}.recordStateBefore`),
		recordStateAfter: n.recordStateAfter === null ? null : De(n.recordStateAfter, `${t}.recordStateAfter`)
	};
}
function Pe(e, t) {
	let n = I(e, t);
	return me(n, M, t), {
		jobId: L(n.jobId, `${t}.jobId`),
		status: Te(n.status, `${t}.status`),
		submittedAt: xe(n.submittedAt, `${t}.submittedAt`),
		completedAt: n.completedAt === null ? null : xe(n.completedAt, `${t}.completedAt`),
		recordCount: ge(n.recordCount, `${t}.recordCount`)
	};
}
function Fe(e, t) {
	return Array.isArray(e) ? e.map((e, n) => {
		let r = `${t}[${String(n)}]`, i = I(e, r);
		return {
			code: L(i.code, `${r}.code`),
			message: L(i.message, `${r}.message`)
		};
	}) : F(t);
}
function Ie(e, t) {
	let n = I(e, t), r = {};
	for (let [e, i] of Object.entries(n)) {
		let n = L(i, `${t}.<entry>`);
		Object.defineProperty(r, e, {
			value: n,
			enumerable: !0,
			configurable: !0,
			writable: !0
		});
	}
	return r;
}
function Le(e, t) {
	let n = I(e, t);
	return {
		candidateId: L(n.candidateId, `${t}.candidateId`),
		origin: ye(n.origin, ne, `${t}.origin`),
		summary: L(n.summary, `${t}.summary`),
		detail: Ie(n.detail, `${t}.detail`),
		preferred: he(n.preferred, `${t}.preferred`)
	};
}
function Re(e, t) {
	let n = I(e, t);
	return Array.isArray(n.candidates) ? {
		conflictId: L(n.conflictId, `${t}.conflictId`),
		family: ke(n.family, `${t}.family`),
		reason: L(n.reason, `${t}.reason`),
		candidates: n.candidates.map((e, n) => Le(e, `${t}.candidates[${String(n)}]`))
	} : F(`${t}.candidates`);
}
function ze(e, t) {
	let n = I(e, t);
	me(n, se, t);
	let r = Object.fromEntries(v.map((e) => [e, L(n[e], `${t}.${e}`)]));
	return r.documentNumber === "" ? r : F(`${t}.documentNumber`);
}
function Be(e, t) {
	let n = I(e, t);
	return me(n, /* @__PURE__ */ new Set(["field", "code"]), t), {
		field: ye(n.field, se, `${t}.field`),
		code: ye(n.code, oe, `${t}.code`)
	};
}
function Ve(e, t) {
	let n = I(e, t);
	return me(n, /* @__PURE__ */ new Set([
		"kind",
		"values",
		"documentNumber",
		"fieldIssues"
	]), t), Array.isArray(n.fieldIssues) ? {
		kind: ye(n.kind, P, `${t}.kind`),
		values: ze(n.values, `${t}.values`),
		documentNumber: ye(n.documentNumber, ae, `${t}.documentNumber`),
		fieldIssues: n.fieldIssues.map((e, n) => Be(e, `${t}.fieldIssues[${String(n)}]`))
	} : F(`${t}.fieldIssues`);
}
function He(e, t) {
	let n = I(e, t);
	return Array.isArray(n.conflicts) ? {
		rowNumber: _e(n.rowNumber, `${t}.rowNumber`),
		state: De(n.state, `${t}.state`),
		displayName: L(n.displayName, `${t}.displayName`),
		reasonSummary: L(n.reasonSummary, `${t}.reasonSummary`),
		reasonDetail: L(n.reasonDetail, `${t}.reasonDetail`),
		submittedValues: Ie(n.submittedValues, `${t}.submittedValues`),
		savedValues: n.savedValues === null ? null : Ie(n.savedValues, `${t}.savedValues`),
		conflicts: n.conflicts.map((e, n) => Re(e, `${t}.conflicts[${String(n)}]`)),
		editor: Ve(n.editor, `${t}.editor`)
	} : F(`${t}.conflicts`);
}
function Ue(e, t) {
	let n = I(e, t);
	return {
		idType: L(n.idType, `${t}.idType`),
		label: L(n.label, `${t}.label`)
	};
}
function We(e, t) {
	let n = I(e, t);
	return me(n, fe, t), {
		changed: ge(n.changed, `${t}.changed`),
		cleared: ge(n.cleared, `${t}.cleared`),
		added: ge(n.added, `${t}.added`)
	};
}
function Ge(e, t) {
	let n = I(e, t);
	return me(n, de, t), Array.isArray(n.holdReasons) ? {
		rowNumber: _e(n.rowNumber, `${t}.rowNumber`),
		displayName: L(n.displayName, `${t}.displayName`),
		state: ye(n.state, ce, `${t}.state`),
		summary: We(n.summary, `${t}.summary`),
		holdReasons: n.holdReasons.map((e, n) => ye(e, le, `${t}.holdReasons[${String(n)}]`)),
		defaultSelected: he(n.defaultSelected, `${t}.defaultSelected`)
	} : F(`${t}.holdReasons`);
}
function Ke(e, t) {
	let n = I(e, t), r = Ee(n.status, `${t}.status`), i = n.outcome === null ? null : ye(n.outcome, re, `${t}.outcome`);
	return r !== "SUCCEEDED" && i !== null ? F(`${t}.outcome`) : {
		rowNumber: _e(n.rowNumber, `${t}.rowNumber`),
		supersededByJobId: be(n.supersededByJobId, `${t}.supersededByJobId`),
		displayName: n.displayName === void 0 ? null : be(n.displayName, `${t}.displayName`),
		idType: L(n.idType, `${t}.idType`),
		id: L(n.id, `${t}.id`),
		issuingCountry: L(n.issuingCountry, `${t}.issuingCountry`),
		uuid: be(n.uuid, `${t}.uuid`),
		submittedValues: Ie(n.submittedValues, `${t}.submittedValues`),
		status: r,
		recordState: Oe(n.recordState, `${t}.recordState`),
		outcome: i,
		errorCode: be(n.errorCode, `${t}.errorCode`),
		errorMessage: be(n.errorMessage, `${t}.errorMessage`)
	};
}
function qe(e) {
	let t = I(e, "response");
	return {
		accessToken: L(t.accessToken, "response.accessToken"),
		expiresIn: _e(t.expiresIn, "response.expiresIn")
	};
}
function Je(e) {
	let t = I(e, "response");
	return Array.isArray(t.items) ? t.items.map((e, t) => {
		let n = `response.items[${String(t)}]`, r = I(e, n);
		return {
			rowNumber: _e(r.rowNumber, `${n}.rowNumber`),
			displayName: L(r.displayName, `${n}.displayName`),
			stateBefore: ye(r.stateBefore, E, `${n}.stateBefore`),
			reasonDetail: L(r.reasonDetail, `${n}.reasonDetail`),
			deletedAt: L(r.deletedAt, `${n}.deletedAt`),
			deletedBy: L(r.deletedBy, `${n}.deletedBy`)
		};
	}) : F("response.items");
}
function Ye(e) {
	return He(e, "response");
}
function Xe(e) {
	return { items: Ae(e, "response").items.map((e, t) => Ue(e, `response.items[${String(t)}]`)) };
}
function Ze(e) {
	let t = I(e, "response");
	return me(t, ue, "response"), Array.isArray(t.items) ? { items: t.items.map((e, t) => Ge(e, `response.items[${String(t)}]`)) } : F("response.items");
}
function Qe(e) {
	let t = I(e, "response");
	return me(t, pe, "response"), {
		jobId: L(t.jobId, "response.jobId"),
		correctedFromJobId: L(t.correctedFromJobId, "response.correctedFromJobId"),
		rowCount: _e(t.rowCount, "response.rowCount"),
		submittedAt: xe(t.submittedAt, "response.submittedAt")
	};
}
function $e(e) {
	let t = I(e, "response");
	return {
		jobId: L(t.jobId, "response.jobId"),
		fileName: L(t.fileName, "response.fileName"),
		status: Te(t.status, "response.status"),
		submittedAt: xe(t.submittedAt, "response.submittedAt"),
		counts: Se(t.counts, "response.counts")
	};
}
function et(e) {
	let t = Ae(e, "response"), n = je(t, "response");
	return {
		items: t.items.map((e, t) => Me(e, `response.items[${String(t)}]`)),
		...n
	};
}
function tt(e) {
	let t = Ae(e, "response"), n = je(t, "response");
	return {
		items: t.items.map((e, t) => Ne(e, `response.items[${String(t)}]`)),
		...n
	};
}
function nt(e) {
	let t = I(e, "response");
	return me(t, te, "response"), Array.isArray(t.correctionJobs) ? {
		jobId: L(t.jobId, "response.jobId"),
		correctionJobs: t.correctionJobs.map((e, t) => Pe(e, `response.correctionJobs[${String(t)}]`)),
		recordsSentToCorrection: ge(t.recordsSentToCorrection, "response.recordsSentToCorrection"),
		recordsDeleted: ge(t.recordsDeleted, "response.recordsDeleted")
	} : F("response.correctionJobs");
}
function rt(e) {
	let t = I(e, "response");
	return {
		...Me(t, "response"),
		correctedFromJobId: be(t.correctedFromJobId, "response.correctedFromJobId"),
		delivery: Ce(t.delivery, "response.delivery"),
		reason: L(t.reason, "response.reason"),
		errors: Fe(t.errors, "response.errors")
	};
}
function it(e) {
	return Ae(e, "response").items.map((e, t) => we(e, `response.items[${String(t)}]`));
}
function at(e) {
	let t = Ae(e, "response"), n = je(t, "response");
	return {
		items: t.items.map((e, t) => Ke(e, `response.items[${String(t)}]`)),
		...n
	};
}
function ot(e) {
	let t = Ae(e, "response"), n = je(t, "response");
	return {
		items: t.items.map((e, t) => He(e, `response.items[${String(t)}]`)),
		...n
	};
}
//#endregion
//#region src/api/errors.ts
var st = "The server returned an unexpected response.", R = class e extends Error {
	status;
	envelope;
	constructor(e, t) {
		super(t.message), this.name = "UamApiError", this.status = e, this.envelope = t;
	}
	static fromBody(t, n) {
		return new e(t, dt(ct(n)));
	}
};
function ct(e) {
	try {
		return JSON.parse(e);
	} catch {
		return;
	}
}
function lt(e) {
	return typeof e == "object" && !!e && !Array.isArray(e);
}
function ut(e) {
	return {
		code: "UNEXPECTED_RESPONSE",
		message: st,
		traceId: e
	};
}
function dt(e, t = "") {
	return !lt(e) || typeof e.code != "string" || typeof e.message != "string" || typeof e.traceId != "string" || e.params !== void 0 && !lt(e.params) ? ut(t) : e.params === void 0 ? {
		code: e.code,
		message: e.message,
		traceId: e.traceId
	} : {
		code: e.code,
		message: e.message,
		params: e.params,
		traceId: e.traceId
	};
}
var ft = [250, 500];
function pt(e, t, n, r) {
	return e === "GET" ? n >= 500 && n <= 599 : e === "POST" && t === "/session" && n === 503 && r === "AUTHENTICATION_UNAVAILABLE";
}
async function mt(e, t, n) {
	for (let r = 1; r <= 3; r += 1) {
		let i = await e(), a = t(i);
		if (!a || r === 3) return {
			value: i,
			attempts: r,
			exhausted: a
		};
		await n(ft[r - 1] ?? 0);
	}
	throw Error("Retry attempts exhausted without a response.");
}
//#endregion
//#region src/api/upload.ts
var ht = class extends Error {
	status;
	body;
	constructor(e, t) {
		super(`upload failed with status ${String(e)}`), this.name = "UploadFailure", this.status = e, this.body = t;
	}
};
function gt(e) {
	return new Promise((t, n) => {
		let r = () => new DOMException("Upload aborted", "AbortError");
		if (e.signal?.aborted === !0) {
			n(r());
			return;
		}
		let i = new XMLHttpRequest();
		i.open("POST", e.url), i.setRequestHeader("Authorization", `Bearer ${e.accessToken}`), i.upload.onprogress = (t) => {
			!t.lengthComputable || t.total === 0 || e.onProgress?.({
				sent: t.loaded,
				total: t.total,
				percent: Math.round(t.loaded / t.total * 100)
			});
		}, i.onload = () => {
			if (i.status >= 200 && i.status < 300) {
				t({
					status: i.status,
					body: i.responseText
				});
				return;
			}
			n(new ht(i.status, i.responseText));
		}, i.onerror = () => {
			n(new ht(0, ""));
		}, i.onabort = () => {
			n(r());
		}, e.signal?.addEventListener("abort", () => {
			i.abort();
		}, { once: !0 }), i.send(e.body);
	});
}
//#endregion
//#region src/api/client.ts
var _t = 3e4, vt = {
	code: "SESSION_EXPIRED",
	message: "The session has expired.",
	traceId: ""
}, yt = class {
	baseUrl;
	fetch;
	sleep;
	now;
	setTimeout;
	clearTimeout;
	onSessionExpired;
	onUnrecoverableError;
	renewalLeadMs;
	onRenewalDue;
	accessToken;
	accessTokenExpiresAt;
	sessionGeneration = 0;
	renewalSequence = 0;
	requestingSession = /* @__PURE__ */ new WeakMap();
	renewalTimer;
	constructor(e) {
		this.baseUrl = bt(e.baseUrl), this.fetch = e.fetch, this.sleep = e.sleep ?? xt, this.now = e.now ?? Date.now, this.setTimeout = e.setTimeout ?? globalThis.setTimeout.bind(globalThis), this.clearTimeout = e.clearTimeout ?? globalThis.clearTimeout.bind(globalThis), this.onSessionExpired = e.onSessionExpired, this.onUnrecoverableError = e.onUnrecoverableError, this.renewalLeadMs = e.renewalLeadMs ?? _t, this.onRenewalDue = e.onRenewalDue;
	}
	async exchangeSession(e) {
		let t = this.nextSessionGeneration();
		this.clearStoredSession();
		let n = await this.transport("/session", {
			method: "POST",
			headers: { Authorization: `Bearer ${e}` }
		}, 200, t), r = await this.readSuccessJson(n), i;
		try {
			i = qe(r);
		} catch {
			throw this.unexpectedResponse(n);
		}
		return t === this.sessionGeneration && this.storeSession(i, t), i;
	}
	async renewSession(e) {
		let { generation: t } = this.authenticatedSessionIdentity(), n = ++this.renewalSequence, r = await this.transport("/session", {
			method: "POST",
			headers: { Authorization: `Bearer ${e}` }
		}, 200, void 0, void 0, !0), i = await this.readSuccessJson(r), a;
		try {
			a = qe(i);
		} catch {
			throw this.unexpectedResponse(r);
		}
		return t === this.sessionGeneration && n === this.renewalSequence && this.storeSession(a, t), a;
	}
	clearSession() {
		this.nextSessionGeneration(), this.clearStoredSession();
	}
	async createBulkJob(e, t, n) {
		let r = new FormData();
		r.set("sourceSystem", n), r.set("reason", t), r.set("file", e);
		let i = await this.authenticatedResponse("/bulk-jobs", {
			method: "POST",
			body: r
		}, 202);
		return this.decodeSuccess(i, $e);
	}
	async createBulkJobWithProgress(e, t, n, r = {}) {
		let i = this.authenticatedSessionIdentity(), a = new FormData();
		a.set("sourceSystem", n), a.set("reason", t), a.set("file", e);
		let o;
		try {
			o = await gt({
				url: this.url("/bulk-jobs"),
				accessToken: i.accessToken,
				body: a,
				onProgress: r.onProgress,
				signal: r.signal
			});
		} catch (e) {
			if (!(e instanceof ht)) throw e;
			let t = R.fromBody(e.status, e.body);
			throw t.status === 401 && this.isCurrentAccessToken(i) && this.expireSession("unauthorized"), t;
		}
		return this.assertCurrentAuthenticatedSession(i), this.decodeUploadBody(o, $e);
	}
	async listBulkJobs(e) {
		let t = await this.authenticatedResponse(`/bulk-jobs${Et(e)}`);
		return this.decodeSuccess(t, et);
	}
	async listAuditEvents(e) {
		let t = await this.authenticatedResponse(`/audit-events${Et(e)}`);
		return this.decodeSuccess(t, tt);
	}
	async getBulkJob(e) {
		let t = await this.authenticatedResponse(`/bulk-jobs/${encodeURIComponent(e)}`);
		return this.decodeSuccess(t, rt);
	}
	async getBulkJobLineage(e) {
		let t = await this.authenticatedResponse(`/bulk-jobs/${encodeURIComponent(e)}/lineage`);
		return this.decodeSuccess(t, nt);
	}
	async listBulkJobRecords(e, t) {
		let n = await this.authenticatedResponse(`/bulk-jobs/${encodeURIComponent(e)}/records${Et(t)}`);
		return this.decodeSuccess(n, at);
	}
	async listNeedsFixRecords(e, t) {
		let n = await this.authenticatedResponse(`/bulk-jobs/${encodeURIComponent(e)}/attention-records${Et(t)}`);
		return this.decodeSuccess(n, ot);
	}
	async getNeedsFixRecord(e, t) {
		let n = await this.authenticatedResponse(`/bulk-jobs/${encodeURIComponent(e)}/records/${encodeURIComponent(t)}`);
		return this.decodeSuccess(n, Ye);
	}
	async getCorrectionsPreview(e) {
		let t = await this.authenticatedResponse(`/bulk-jobs/${encodeURIComponent(e)}/corrections-preview`);
		return this.decodeSuccess(t, Ze);
	}
	async saveRecordFix(e, t, n) {
		let r = await this.authenticatedResponse(`/bulk-jobs/${encodeURIComponent(e)}/records/${encodeURIComponent(t)}/fix`, St("PUT", n));
		return this.decodeSuccess(r, Ye);
	}
	async submitCorrections(e, t) {
		let n = await this.authenticatedResponse(`/bulk-jobs/${encodeURIComponent(e)}/submit-corrections`, St("POST", { rowNumbers: t }), 202);
		return this.decodeSuccess(n, Qe);
	}
	async deleteRecord(e, t) {
		let n = await this.authenticatedResponse(`/bulk-jobs/${encodeURIComponent(e)}/records/${encodeURIComponent(t)}/delete`, { method: "POST" });
		return this.decodeSuccess(n, Ye);
	}
	async restoreRecord(e, t) {
		let n = await this.authenticatedResponse(`/bulk-jobs/${encodeURIComponent(e)}/records/${encodeURIComponent(t)}/restore`, { method: "POST" });
		return this.decodeSuccess(n, Ye);
	}
	async listDeletedRecords(e) {
		let t = await this.authenticatedResponse(`/bulk-jobs/${encodeURIComponent(e)}/deleted-records`);
		return this.decodeSuccess(t, Je);
	}
	async getIdTypes() {
		let e = await this.authenticatedResponse("/id-types");
		return this.decodeSuccess(e, Xe);
	}
	async downloadRejectionReport(e) {
		let t = await this.authenticatedResponse(`/bulk-jobs/${encodeURIComponent(e)}/rejection-report`), n;
		try {
			n = await t.blob();
		} finally {
			this.assertSessionOutlivedBody(t);
		}
		return {
			blob: n,
			fileName: Dt(t.headers.get("Content-Disposition"))
		};
	}
	async getUploadLimits() {
		try {
			let e = await this.authenticatedResponse("/upload-limits");
			return await this.decodeSuccess(e, it);
		} catch (e) {
			if (e instanceof R && e.status === 404) return null;
			throw e;
		}
	}
	async authenticatedResponse(e, t = {}, n = 200) {
		let r = this.authenticatedSessionIdentity(), i = new Headers(t.headers);
		return i.set("Authorization", `Bearer ${r.accessToken}`), this.transport(e, {
			...t,
			headers: i
		}, n, void 0, r);
	}
	async transport(e, t, n, r, i, a = !1) {
		let o = t.method ?? "GET", s = await mt(async () => {
			this.assertCurrentAuthenticatedSession(i);
			let r = await this.fetch(this.url(e), t);
			return {
				response: r,
				error: r.status === n ? void 0 : r.ok ? this.unexpectedResponse(r) : await this.responseError(r)
			};
		}, (t) => pt(o, e, t.response.status, t.error?.envelope.code), this.sleep);
		if (s.value.error === void 0) return this.assertCurrentAuthenticatedSession(i), i !== void 0 && this.requestingSession.set(s.value.response, i), s.value.response;
		let c = s.value.error, l = this.isCurrentRequest(r, i);
		throw !a && s.exhausted && l && this.onUnrecoverableError(c), !a && c.status === 401 && l ? this.expireSession("unauthorized") : !a && c.status === 403 && (c.envelope.code === "HOST_ORIGIN_MISMATCH" || c.envelope.code === "ORIGIN_NOT_ALLOWED") && l && this.onUnrecoverableError(c), c;
	}
	async responseError(e) {
		let t = await Ct(e);
		return new R(e.status, dt(t, Tt(e)));
	}
	async readSuccessJson(e) {
		try {
			return await e.json();
		} catch (t) {
			throw wt(t) ? this.unexpectedResponse(e) : t;
		}
	}
	assertSessionOutlivedBody(e) {
		let t = this.requestingSession.get(e);
		if (t === void 0) throw new R(401, vt);
		this.assertCurrentAuthenticatedSession(t);
	}
	async decodeSuccess(e, t) {
		let n;
		try {
			n = await this.readSuccessJson(e);
		} finally {
			this.assertSessionOutlivedBody(e);
		}
		try {
			return t(n);
		} catch {
			throw this.unexpectedResponse(e);
		}
	}
	decodeUploadBody(e, t) {
		try {
			return t(JSON.parse(e.body));
		} catch {
			throw new R(e.status, dt(void 0));
		}
	}
	unexpectedResponse(e) {
		return new R(e.status, dt(void 0, Tt(e)));
	}
	nextSessionGeneration() {
		return this.sessionGeneration += 1, this.sessionGeneration;
	}
	authenticatedSessionIdentity() {
		if (this.accessToken === void 0) throw new R(401, vt);
		return {
			generation: this.sessionGeneration,
			accessToken: this.accessToken
		};
	}
	assertCurrentAuthenticatedSession(e) {
		if (e !== void 0 && !this.isCurrentAuthenticatedSession(e)) throw new R(401, vt);
	}
	isCurrentAuthenticatedSession(e) {
		return e.generation === this.sessionGeneration;
	}
	isCurrentAccessToken(e) {
		return this.isCurrentAuthenticatedSession(e) && e.accessToken === this.accessToken;
	}
	isCurrentRequest(e, t) {
		return t === void 0 ? e === void 0 || e === this.sessionGeneration : this.isCurrentAccessToken(t);
	}
	storeSession(e, t) {
		this.clearRenewalTimer(), this.accessToken = e.accessToken, this.accessTokenExpiresAt = this.now() + e.expiresIn * 1e3;
		let n = Math.max(0, this.accessTokenExpiresAt - this.now() - this.renewalLeadMs);
		this.renewalTimer = this.setTimeout(() => {
			if (t !== this.sessionGeneration) return;
			if (this.onRenewalDue === void 0) {
				this.expireSession("expired");
				return;
			}
			let e = Math.max(0, (this.accessTokenExpiresAt ?? this.now()) - this.now());
			this.renewalTimer = this.setTimeout(() => {
				t === this.sessionGeneration && this.expireSession("expired");
			}, e), this.onRenewalDue();
		}, n);
	}
	expireSession(e) {
		this.nextSessionGeneration(), this.clearStoredSession(), this.onSessionExpired(e);
	}
	clearStoredSession() {
		this.accessToken = void 0, this.accessTokenExpiresAt = void 0, this.clearRenewalTimer();
	}
	clearRenewalTimer() {
		this.renewalTimer !== void 0 && (this.clearTimeout(this.renewalTimer), this.renewalTimer = void 0);
	}
	url(e) {
		return this.baseUrl === "/" ? e : `${this.baseUrl}${e}`;
	}
};
function bt(e) {
	return e.length > 1 && e.endsWith("/") ? e.slice(0, -1) : e;
}
function xt(e) {
	return new Promise((t) => {
		globalThis.setTimeout(t, e);
	});
}
function St(e, t) {
	return {
		method: e,
		headers: { "Content-Type": "application/json" },
		body: JSON.stringify(t)
	};
}
async function Ct(e) {
	try {
		return await e.json();
	} catch (e) {
		if (wt(e)) return;
		throw e;
	}
}
function wt(e) {
	return e instanceof SyntaxError;
}
function Tt(e) {
	return e.headers.get("x-request-id") ?? e.headers.get("x-correlation-id") ?? e.headers.get("trace-id") ?? "";
}
function Et(e) {
	if (e === void 0) return "";
	let t = new URLSearchParams(), n = e;
	n.category !== void 0 && t.set("category", n.category), n.outcome !== void 0 && t.set("outcome", n.outcome), "status" in e && t.set("status", e.status), "state" in e && t.set("state", e.state);
	for (let n of ["page", "pageSize"]) {
		let r = e[n];
		r !== void 0 && t.set(n, String(r));
	}
	let r = t.toString();
	return r === "" ? "" : `?${r}`;
}
function Dt(e) {
	if (e === null || /[\r\n]/.test(e)) return;
	let t = /(?:^|;)\s*filename\*\s*=\s*([^;]*)/i.exec(e);
	if (t !== null) {
		let e = t[1]?.trim() ?? "", n = /^UTF-8''(.+)$/i.exec(e);
		if (n === null) return;
		try {
			return Ot(decodeURIComponent(n[1] ?? ""));
		} catch {
			return;
		}
	}
	let n = /(?:^|;)\s*filename\s*=\s*(?:"([^"]*)"|([^;]*))/i.exec(e);
	if (n !== null) return Ot((n[1] ?? n[2] ?? "").trim());
}
function Ot(e) {
	let t = e.trim();
	return t === "" || /[\r\n\\/]/.test(t) ? void 0 : t;
}
//#endregion
//#region src/hooks/useJobPolling.ts
var kt = 5e3, At = 3e4, jt = [
	"VALIDATION_FAILED",
	"COMPLETED",
	"COMPLETED_WITH_ERRORS",
	"FAILED",
	"CANCELLED"
];
function Mt({ client: e, jobId: t, filter: n, page: r, pageSize: i, onCompleted: a }) {
	let [o, s] = (0, c.useState)(null), [l, u] = (0, c.useState)(null), [d, f] = (0, c.useState)(null), p = (0, c.useRef)(/* @__PURE__ */ new Set()), m = (0, c.useRef)(a);
	return (0, c.useEffect)(() => {
		m.current = a;
	}, [a]), (0, c.useEffect)(() => {
		let a, o = new AbortController(), c = !1, l = kt;
		function d() {
			return o.signal.aborted;
		}
		function h() {
			clearTimeout(a), a = void 0;
		}
		function g(e) {
			d() || document.hidden || (h(), a = setTimeout(() => {
				a = void 0, v();
			}, e));
		}
		function _() {
			let e = l;
			l = Math.min(l * 2, At), g(e);
		}
		async function v() {
			if (d() || document.hidden || c) return;
			c = !0;
			let a;
			try {
				a = await e.getBulkJob(t);
			} catch (e) {
				c = !1, d() || (f(e), _());
				return;
			}
			if (d()) {
				c = !1;
				return;
			}
			s(a);
			let o = n === "ALL" ? {
				page: r,
				pageSize: i
			} : {
				status: n,
				page: r,
				pageSize: i
			}, h;
			try {
				let n = await e.listBulkJobRecords(t, o);
				d() || u(n);
			} catch (e) {
				h = e;
			}
			if (c = !1, !d()) {
				if (h === void 0 ? (f(null), l = kt) : f(h), jt.includes(a.status)) {
					p.current.has(a.jobId) || (p.current.add(a.jobId), m.current(a));
					return;
				}
				h === void 0 ? g(kt) : _();
			}
		}
		function y() {
			h(), document.hidden || v();
		}
		return document.hidden || v(), document.addEventListener("visibilitychange", y), () => {
			o.abort(), h(), document.removeEventListener("visibilitychange", y);
		};
	}, [
		e,
		n,
		t,
		r,
		i
	]), {
		job: o,
		records: l,
		error: d
	};
}
//#endregion
//#region src/hooks/useJobList.ts
function Nt(e) {
	return e !== null && e.items.some((e) => !jt.includes(e.status));
}
function Pt({ client: e, enabled: t = !0, filter: n, page: r, pageSize: i }) {
	let [a, o] = (0, c.useState)(null), [s, l] = (0, c.useState)(null), [u, d] = (0, c.useState)(!1), f = (0, c.useRef)(() => {}), p = (0, c.useCallback)(() => {
		f.current();
	}, []);
	return (0, c.useEffect)(() => {
		if (!t) {
			f.current = () => {}, o(null), l(null), d(!1);
			return;
		}
		let a, s = new AbortController(), c = !1, u = !1, p = kt;
		function m() {
			return s.signal.aborted;
		}
		function h() {
			clearTimeout(a), a = void 0;
		}
		function g(e) {
			if (m() || document.hidden) {
				d(!1);
				return;
			}
			h(), d(!0), a = setTimeout(() => {
				a = void 0, _();
			}, e);
		}
		async function _() {
			if (m() || document.hidden || c) return;
			c = !0;
			let t;
			try {
				t = await e.listBulkJobs(n === "ALL" ? {
					page: r,
					pageSize: i
				} : {
					status: n,
					page: r,
					pageSize: i
				});
			} catch (e) {
				if (c = !1, !m()) {
					if (l(e), u) u = !1, p = kt, _();
					else {
						let e = p;
						p = Math.min(p * 2, At), g(e);
					}
				}
				return;
			}
			if (c = !1, !m()) {
				if (o(t), l(null), p = kt, u) {
					u = !1, _();
					return;
				}
				Nt(t) ? g(kt) : (h(), d(!1));
			}
		}
		function v() {
			h(), document.hidden ? d(!1) : _();
		}
		return f.current = () => {
			m() || (h(), p = kt, document.hidden ? d(!1) : c ? u = !0 : _());
		}, document.hidden || _(), document.addEventListener("visibilitychange", v), () => {
			s.abort(), f.current = () => {}, h(), document.removeEventListener("visibilitychange", v);
		};
	}, [
		e,
		t,
		n,
		r,
		i
	]), {
		jobs: a,
		error: s,
		polling: u,
		retry: p
	};
}
//#endregion
//#region src/i18n/en-SG.ts
var Ft = {
	"navigation.label": "Bulk update navigation",
	"navigation.jobs": "Jobs",
	"navigation.upload": "Upload",
	"upload.heading": "Upload client data file",
	"upload.drop": "Drop your file here, or browse",
	"upload.browse": "Browse files",
	"upload.accepted": "Accepted: .csv and .xlsx",
	"upload.limit.csv": "CSV — up to {maxBytes} or {maxRows} rows",
	"upload.limit.xlsx": "Excel — up to {maxBytes} or {maxRows} rows",
	"upload.template": "Download template",
	"upload.sourceSystem.label": "Source system",
	"upload.sourceSystem.placeholder": "Select the source system…",
	"upload.sourceSystem.option.utrade": "UTrade",
	"upload.sourceSystem.option.subs8": "SUBS8",
	"upload.sourceSystem.option.deltacfd": "DeltaCFD",
	"upload.sourceSystem.option.fnz": "FNZ",
	"upload.reason.label": "Reason for this update",
	"upload.reason.placeholder": "Why are you making these changes?",
	"upload.reason.counter": "{used} / {max}",
	"upload.remove": "Remove",
	"upload.cancel": "Cancel",
	"upload.submit": "Submit",
	"upload.submitting": "Submitting…",
	"upload.progress": "Uploading… {percent}% — {sent} of {total}",
	"upload.invalid.noFile": "Select a file to upload.",
	"upload.invalid.noSourceSystem": "Select the source system this file came from.",
	"upload.invalid.noReason": "A reason is required.",
	"upload.invalid.reasonTooLong": "Keep the reason under 500 characters.",
	"upload.invalid.extension": "That file type isn't supported. Upload a .csv or .xlsx file.",
	"dashboard.heading": "Bulk update jobs",
	"dashboard.filter.label": "Filter jobs by status",
	"dashboard.upload": "Upload a file",
	"dashboard.empty": "You haven't submitted any jobs yet.",
	"dashboard.emptyFiltered": "No jobs match this filter.",
	"dashboard.refreshing": "Refreshing every 5s",
	"dashboard.column.file": "File",
	"dashboard.column.submitted": "Submitted",
	"dashboard.column.result": "Result",
	"dashboard.open": "Open {fileName}",
	"dashboard.result.progress": "{done} of {total}",
	"dashboard.result.succeeded": "{n} succeeded",
	"dashboard.result.mixed": "{ok} succeeded · {bad} failed",
	"dashboard.result.nothing": "Nothing was written",
	"results.validating": "Validating {total} rows…",
	"results.validating.detail": "Checking every row before anything is written.",
	"results.processing": "Processing {done} of {total} · refreshing every 5s",
	"results.deliveryFailure.heading": "CMP batch failed",
	"results.deliveryFailure.incomplete": "Individual results are not fully confirmed.",
	"results.deliveryFailure.unresolved": "{pending} rows remain unresolved and need attention.",
	"results.deliveryFailure.checking": "UAM is still checking for individual results.",
	"results.deliveryFailure.stopped": "UAM has stopped checking for individual results.",
	"results.completed": "Completed · {succeeded} of {total}",
	"results.completedWithErrors": "Completed with errors · {succeeded} of {total}",
	"results.validationFailed": "Validation failed",
	"results.failed": "This job could not be processed.",
	"results.cancelled": "This job was cancelled.",
	"results.loading": "Loading job results…",
	"results.loadingRecords": "Loading rows…",
	"results.uploadAnother": "Upload another file",
	"results.downloadReport": "Download rejection report",
	"results.downloadReport.detail": "{failed} rows, as CSV, with the reason for each.",
	"results.rejectionReportFilename": "rejected-rows.csv",
	"results.empty": "No rows match this filter.",
	"results.backToJobs": "Back to all jobs",
	"results.lineage.source": "View source job",
	"results.lineage.replacement": "View replacement job",
	"results.lineage.replacementTitle": "Correction sent in another job",
	"results.lineage.replacementDescription": "Open the replacement without leaving this workflow.",
	"results.tab.all": "All",
	"results.tab.succeeded": "Succeeded",
	"needsFix.tab": "Needs fix",
	"results.tab.attention": "Needs attention",
	"results.tab.deleted": "Deleted",
	"results.tab.failed": "Failed",
	"results.tab.pending": "Pending",
	"results.column.row": "Row",
	"results.column.name": "Name",
	"results.column.document": "Identity document",
	"results.column.submittedValues": "Submitted values",
	"results.column.status": "Status",
	"results.column.state": "State",
	"results.column.result": "Result",
	"results.row.unnamed": "Row {row}",
	"results.detail.show": "Show row detail",
	"results.detail.hide": "Hide row detail",
	"results.detail.outcome": "Outcome",
	"results.document.number": "Document number",
	"results.document.numberWithheld": "Withheld — no approved display mask",
	"results.document.uuid": "Client UUID",
	"results.document.uuidUnmatched": "Not matched yet",
	"results.header.status": "Status",
	"results.header.submittedBy": "Submitted by",
	"results.header.submittedAt": "Submitted at",
	"results.header.reason": "Reason",
	"results.count.total": "Total",
	"results.count.pending": "Pending",
	"results.count.succeeded": "Succeeded",
	"results.count.failed": "Failed",
	"results.count.skipped": "Skipped",
	"results.count.unknown": "Not available yet",
	"results.value.none": "No additional values",
	"results.field.dob": "Date of birth",
	"results.field.name": "Name",
	"results.field.mobile": "Mobile",
	"results.field.email": "Email",
	"needsFix.queue.heading": "Rows that need fixes",
	"needsFix.queue.count": "{count} rows",
	"needsFix.queue.row": "ROW {row}",
	"needsFix.queue.resolved": "Processed",
	"needsFix.queue.savedWithIssues": "Saved, still needs fixes",
	"needsFix.editor.notKept": "Original upload values were not kept for this older row. Enter them again.",
	"needsFix.editor.notCorrectable": "This row cannot be safely represented in this editor. Delete it or correct it in a new upload.",
	"needsFix.document.uploaded": "Document number is on file. Leave blank to keep the uploaded number.",
	"needsFix.document.draft": "A new document number is saved in this draft. Leave blank to keep it.",
	"needsFix.cmp.source": "Reported by CMP",
	"needsFix.group.identity": "Identity",
	"needsFix.group.document": "Identification document",
	"needsFix.group.email": "Email",
	"needsFix.group.mobile": "Mobile",
	"needsFix.group.address": "Address",
	"needsFix.field.fullLegalName": "Full legal name",
	"needsFix.field.dateOfBirth": "Date of birth",
	"needsFix.field.nationalities": "Nationalities",
	"needsFix.field.countryOfResidence": "Country of residence",
	"needsFix.field.documentType": "Document type",
	"needsFix.field.documentNumber": "Document number",
	"needsFix.field.issuingCountry": "Issuing country",
	"needsFix.field.issueDate": "Issue date",
	"needsFix.field.expiryDate": "Expiry date",
	"needsFix.field.documentStatus": "Document status",
	"needsFix.field.emailAddress": "Email address",
	"needsFix.field.emailType": "Email type",
	"needsFix.field.emailPreferred": "Preferred email",
	"needsFix.field.emailVerified": "Email verified",
	"needsFix.field.countryCallingCode": "Country calling code",
	"needsFix.field.mobileNumber": "Mobile number",
	"needsFix.field.phoneType": "Phone type",
	"needsFix.field.mobilePreferred": "Preferred mobile",
	"needsFix.field.mobileVerified": "Mobile verified",
	"needsFix.field.addressType": "Address type",
	"needsFix.field.addressLine1": "Address line 1",
	"needsFix.field.addressLine2": "Address line 2",
	"needsFix.field.building": "Building",
	"needsFix.field.unit": "Unit",
	"needsFix.field.city": "City",
	"needsFix.field.stateProvince": "State or province",
	"needsFix.field.postalCode": "Postal code",
	"needsFix.field.countryCode": "Country code",
	"needsFix.field.effectiveFrom": "Effective from",
	"needsFix.field.effectiveTo": "Effective to",
	"needsFix.field.notProvided": "Not provided",
	"needsFix.option.invalid": "{value} (not allowed)",
	"needsFix.issue.REQUIRED": "Enter a value.",
	"needsFix.issue.INVALID_DATE": "Enter a real date in YYYY-MM-DD format.",
	"needsFix.issue.INVALID_COUNTRY_CODE": "Enter a two-letter country code.",
	"needsFix.issue.INVALID_NATIONALITIES": "Enter a non-empty JSON array of two-letter country codes.",
	"needsFix.issue.NOT_AN_OPTION": "Choose an available option.",
	"needsFix.issue.INVALID_EMAIL": "Enter a valid email address.",
	"needsFix.issue.INVALID_CALLING_CODE": "Enter + followed by 1 to 4 digits; the first digit cannot be 0.",
	"needsFix.issue.INVALID_MOBILE_NUMBER": "Enter 4 to 20 digits.",
	"needsFix.issue.INVALID_YES_NO": "Choose Yes or No.",
	"needsFix.issue.DATE_ORDER": "Enter a date on or after the related start date.",
	"needsFix.issue.UNKNOWN_DOCUMENT_TYPE": "Choose a recognised document type.",
	"needsFix.edited": "Edited",
	"needsFix.edited.was": "was {value}",
	"needsFix.edited.wasEmpty": "Edited · was empty",
	"needsFix.conflict.hint": "Keep what is current. Anything removed is deleted from the client record.",
	"needsFix.conflict.fromUpload": "From your file",
	"needsFix.conflict.onRecord": "On record · {detail}",
	"needsFix.conflict.keep": "Keep",
	"needsFix.conflict.remove": "Remove",
	"needsFix.conflict.preferred": "Preferred",
	"needsFix.conflict.removalCount": "{n} address will be deleted when you resubmit this row.",
	"needsFix.conflict.needOneKeep": "Keep at least one candidate in every conflict before resubmitting.",
	"needsFix.action.skip": "Skip this row",
	"needsFix.action.skipConfirm": "Skip this row? It will never be written to the client record.",
	"needsFix.action.save": "Save for later",
	"needsFix.action.resubmit": "Resubmit row",
	"needsFix.delete": "Delete this row",
	"needsFix.deleteConfirm.title": "Delete row {row}?",
	"needsFix.deleteConfirm.body": "This removes the row only from this UAM job. Data already created in CMP is not removed.",
	"needsFix.deleteConfirm.draft": "The saved draft for this row will also be discarded.",
	"needsFix.deleteConfirm.restore": "You can restore this row from Deleted.",
	"needsFix.deleteConfirm.cancel": "Cancel",
	"needsFix.deleteConfirm.confirm": "Delete row",
	"needsFix.deleteConfirm.deleting": "Deleting…",
	"needsFix.position": "Row {row} · {index} of {total}",
	"needsFix.empty": "No rows need a fix.",
	"needsFix.loading": "Loading rows that need fixes…",
	"needsFix.saved": "Row {row} was saved for later.",
	"needsFix.resubmitted": "Row {row} was resubmitted.",
	"needsFix.skipped": "Row {row} was skipped.",
	"deleted.caption": "Deleted rows",
	"deleted.column.was": "Was",
	"deleted.column.deleted": "Deleted",
	"deleted.column.action": "Action",
	"deleted.restoring": "Restoring…",
	"deleted.restored": "Row {row} was restored.",
	"deleted.restore": "Restore",
	"deleted.emptyTitle": "Nothing deleted",
	"deleted.emptyBody": "Rows you delete are kept here until the job closes.",
	"deleted.deletedBy": "Deleted by {operator}",
	"corrections.submit.open": "Submit corrected rows ({count})",
	"corrections.toolbar.title": "Corrected rows",
	"corrections.toolbar.description": "Review saved drafts before sending them together as one new job.",
	"corrections.submit.title": "Send corrected rows as one new job",
	"corrections.submit.description": "These rows leave as a single job. The originals stay in this job and link to the new one.",
	"corrections.submit.refreshing": "Refreshing the checklist…",
	"corrections.submit.close": "Close dialog",
	"corrections.submit.reviewed": "{count} drafts reviewed",
	"corrections.submit.ready": "{count} ready",
	"corrections.submit.row": "Row {row}",
	"corrections.submit.changed": "{count} changed",
	"corrections.submit.cleared": "{count} cleared",
	"corrections.submit.added": "{count} added",
	"corrections.submit.hold.UNANSWERED_CONFLICT": "Answer every conflict before sending, or select this row anyway.",
	"corrections.submit.hold.FIELD_ISSUES": "Fix the highlighted fields before sending, or select this row anyway.",
	"corrections.submit.hold.INVESTIGATE_STATE": "This row still needs investigation; select it only if it is ready.",
	"corrections.submit.selected": "{selected} of {total} selected",
	"corrections.submit.held": "{count} held",
	"corrections.submit.cancel": "Cancel",
	"corrections.submit.send": "Send {count} rows",
	"corrections.submit.sending": "Sending…",
	"corrections.submit.duplicateAction": "Open job {existingJobId}",
	"needsFix.option.Current": "Current",
	"needsFix.option.Expired": "Expired",
	"needsFix.option.Replaced": "Replaced",
	"needsFix.option.Revoked": "Revoked",
	"needsFix.option.Unknown": "Unknown",
	"needsFix.option.PERSONAL": "Personal",
	"needsFix.option.WORK": "Work",
	"needsFix.option.ALTERNATE": "Alternate",
	"needsFix.option.MOBILE": "Mobile",
	"needsFix.option.HOME": "Home",
	"needsFix.option.OFFICE": "Office",
	"needsFix.option.RESIDENTIAL_ADDRESS": "Residential address",
	"needsFix.option.MAILING_ADDRESS": "Mailing address",
	"needsFix.option.Yes": "Yes",
	"needsFix.option.No": "No",
	"jobStatus.RECEIVED": "Received",
	"jobStatus.VALIDATING": "Validating",
	"jobStatus.VALIDATION_FAILED": "Validation failed",
	"jobStatus.READY": "Ready",
	"jobStatus.PROCESSING": "Processing",
	"jobStatus.COMPLETED": "Completed",
	"jobStatus.COMPLETED_WITH_ERRORS": "Completed with errors",
	"jobStatus.FAILED": "Failed",
	"jobStatus.CANCELLED": "Cancelled",
	"status.PENDING": "Pending",
	"status.SUCCEEDED": "Succeeded",
	"status.FAILED": "Failed",
	"status.SKIPPED": "Skipped",
	"state.PENDING": "Pending",
	"state.SENT": "Sent",
	"state.RESOLVED": "Resolved",
	"state.NEEDS_FIX": "Needs fix",
	"state.AWAITING_REVIEW": "Awaiting review",
	"state.INVESTIGATE": "Needs investigation",
	"state.DISMISSED": "Deleted",
	"state.UNKNOWN": "Unknown",
	"outcome.CREATED": "New",
	"outcome.UPDATED": "Updated",
	"page.of": "Page {page} of {pages}",
	"page.previous": "Previous",
	"page.next": "Next",
	"error.FILE_TOO_LARGE": "This file is {actualBytes}. {format} files are limited to {maxBytes}.",
	"error.TOO_MANY_ROWS": "This file has more than {maxRows} rows, which is the {format} limit. Split it, or save it as CSV.",
	"error.TOO_MANY_ROWS.csvLimit": "CSV files take up to {csvMaxRows} rows.",
	"error.UNSUPPORTED_FILE_TYPE": "That file type isn't supported. Upload a .csv or .xlsx file.",
	"error.DUPLICATE_UPLOAD": "This file has already been submitted.",
	"error.DUPLICATE_UPLOAD.action": "Open job {existingJobId}",
	"error.MISSING_COLUMN": "The file is missing a required column: {column}. Nothing was written.",
	"error.INVALID_HEADER_ROW": "The header row is missing or repeats a required column.",
	"error.EMPTY_FILE": "The file contains a header row and no data rows.",
	"error.ALL_ROWS_REJECTED": "Every row failed structural validation.",
	"error.ID_TYPE_MISSING": "Identity document type is required.",
	"error.ID_TYPE_UNKNOWN": "Identity document type is not permitted.",
	"error.ID_MISSING": "Identity document number is required.",
	"error.ID_TOO_LONG": "Identity document number is too long.",
	"error.ISSUING_COUNTRY_MISSING": "Issuing country is required.",
	"error.ISSUING_COUNTRY_INVALID": "Issuing country must be a two-letter country code.",
	"error.DOB_INVALID": "Date of birth must be a real date in YYYY-MM-DD format.",
	"error.NAME_TOO_LONG": "Name is too long.",
	"error.MOBILE_INVALID": "Mobile must contain a calling code and number.",
	"error.EMAIL_TOO_LONG": "Email address is too long.",
	"error.EMAIL_INVALID": "Email address is invalid.",
	"error.NO_VALUES_TO_APPLY": "The row identifies a client but changes nothing.",
	"error.DOB_REQUIRED_FOR_NEW_CLIENT": "Date of birth is required for a new client.",
	"error.NAME_REQUIRED_FOR_NEW_CLIENT": "Name is required for a new client.",
	"error.INTERNAL_ERROR": "Something went wrong on our side. Your file was not submitted.",
	"error.INTERNAL_ERROR.trace": "Quote this reference to support: {traceId}",
	"error.HOST_ORIGIN_MISMATCH": "This page isn't set up to use bulk update. Contact your administrator.",
	"error.ROUTE_NOT_FOUND": "Bulk update is temporarily unavailable. Contact your administrator.",
	"error.sessionExpired": "Your session expired. Reconnecting…",
	"error.retry": "Try again",
	"persisted.access.denied": "Access Denied",
	"persisted.access.noAccess": "No Access Assigned",
	"persisted.access.changed": "Your access has changed",
	"persisted.access.moduleNotConnected": "Module not connected",
	"persisted.access.assignGroup": "Contact an administrator to assign a group to your account.",
	"persisted.access.moduleDescription": "This page has not been connected to the portal.",
	"persisted.access.description": "Your current access does not allow this page. Return to an available page.",
	"persisted.access.back": "Back to {page}",
	"persisted.session.idleWarning": "Your session will expire due to inactivity",
	"persisted.session.absoluteWarning": "Your session will end in 5 minutes",
	"persisted.session.remaining": "Your session will expire in {minutes} minutes.",
	"persisted.session.continue": "Continue session",
	"persisted.session.logout": "Log out",
	"persisted.session.reauthenticate": "Re-authenticate now",
	"persisted.session.switchAccount": "Switch account",
	"persisted.connection.platformDisabled": "Platform access unavailable",
	"persisted.connection.identityNotLinked": "Account not linked",
	"persisted.connection.userInactive": "Account inactive",
	"persisted.connection.platformDescription": "UAM access is unavailable for this platform. Contact an administrator.",
	"persisted.connection.identityDescription": "Your account is not linked to UAM. Contact an administrator.",
	"persisted.connection.userDescription": "Your UAM account is not active. Contact an administrator.",
	"persisted.session.remainingOne": "Your session will expire in 1 minute.",
	"persisted.container.minimumDescription": "The minimum supported size is 1024 × 640.",
	"persisted.container.measuring": "Measuring the available space…"
}, It = {
	"portal.app.navigationLabel": "UAM modules",
	"portal.app.nextPhaseBadge": "Next phase",
	"portal.app.demoBadge": "DEMO",
	"portal.app.logout": "Log out",
	"portal.app.nextPhase.auditDescription": "Search and export who did what in UAM.",
	"portal.app.nextPhase.rulesDescription": "Manage users, groups, permissions and platform rules.",
	"portal.app.nextPhase.defaultDescription": "This module is planned for a later phase.",
	"portal.app.backToDashboard": "Back to Dashboard",
	"portal.app.leaveTitle": "Leave Upload?",
	"portal.app.leaveDescription": "Your selected file and form details will be cleared.",
	"portal.app.leaveConfirm": "Leave",
	"portal.app.leaveCancel": "Stay on Upload",
	"portal.app.busyNotice": "Upload in progress. Please wait.",
	"portal.app.dismiss": "Dismiss",
	"portal.app.minimumTitle": "Enlarge the window to use UAM",
	"portal.app.minimumDescription": "The minimum supported size is 960 × 560."
}, Lt = Object.freeze({
	"portal.audit.title": "Audit History",
	"portal.audit.subtitle": "Who did what to your bulk jobs and records, newest first. Times shown in UTC+08:00 (Singapore).",
	"portal.audit.scope.title": "What this view covers",
	"portal.audit.scope.body": "Uploads, corrections, job results, dismissals and restores for the jobs you submitted. Sign-ins, saved drafts and downloads are not recorded yet; they come with the full audit trail in the next phase.",
	"portal.audit.filters.label": "Filter audit events",
	"portal.audit.filters.category": "Category",
	"portal.audit.filters.categoryAll": "All categories",
	"portal.audit.filters.outcome": "Outcome",
	"portal.audit.filters.outcomeAll": "All outcomes",
	"portal.audit.filters.apply": "Apply filters",
	"portal.audit.filters.clearAll": "Clear all",
	"portal.audit.filters.chip": "{name}: {value}",
	"portal.audit.filters.removeChip": "Remove filter {name}: {value}",
	"portal.audit.category.JOB": "Job",
	"portal.audit.category.DATA_CHANGE": "Data change",
	"portal.audit.severity.INFO": "Info",
	"portal.audit.severity.WARNING": "Warning",
	"portal.audit.outcome.SUCCEEDED": "Succeeded",
	"portal.audit.outcome.FAILED": "Failed",
	"portal.audit.outcome.CANCELLED": "Cancelled",
	"portal.audit.event.BULK_JOB_CREATED": "Bulk upload submitted",
	"portal.audit.event.CORRECTION_SUBMITTED": "Corrections submitted",
	"portal.audit.event.BULK_JOB_FINISHED": "Bulk job finished",
	"portal.audit.event.RECORD_DISMISSED": "Record dismissed",
	"portal.audit.event.RECORD_RESTORED": "Record restored",
	"portal.audit.table.caption": "Audit events",
	"portal.audit.table.timestamp": "Timestamp",
	"portal.audit.table.event": "Event",
	"portal.audit.table.actor": "Actor",
	"portal.audit.table.severity": "Severity",
	"portal.audit.table.outcome": "Outcome",
	"portal.audit.table.jobRef": "Job {jobId}",
	"portal.audit.table.jobRowRef": "Job {jobId}, row {row}",
	"portal.audit.table.rowLabel": "Show details of {event} at {time}",
	"portal.audit.actor.system": "UAM (system)",
	"portal.audit.detail.none": "Select an event to see its details.",
	"portal.audit.detail.eventId": "Event ID",
	"portal.audit.detail.category": "Category",
	"portal.audit.detail.severity": "Severity",
	"portal.audit.detail.outcome": "Outcome",
	"portal.audit.detail.occurredAt": "Occurred",
	"portal.audit.detail.actor": "Actor",
	"portal.audit.detail.job": "Job",
	"portal.audit.detail.correctsJob": "Corrects job",
	"portal.audit.detail.row": "Row",
	"portal.audit.detail.jobStatus": "Job status",
	"portal.audit.detail.recordCount": "Records in job",
	"portal.audit.detail.originatingSystem": "Source system",
	"portal.audit.detail.recordState": "Record state",
	"portal.audit.detail.recordStateChange": "{before} changed to {after}",
	"portal.audit.loading": "Loading audit events",
	"portal.audit.error.title": "Audit events could not be loaded",
	"portal.audit.error.message": "Try again in a moment.",
	"portal.audit.denied.title": "Access denied",
	"portal.audit.denied.message": "Your account cannot view audit events.",
	"portal.audit.empty.title": "No audit events yet",
	"portal.audit.empty.description": "Events appear here after you upload a file.",
	"portal.audit.filteredEmpty.title": "No events match these filters",
	"portal.audit.filteredEmpty.description": "Clear the filters to see every event."
}), Rt = {
	"portal.auth.eyebrow": "Connection",
	"portal.auth.unable.title": "Unable to connect to UAM",
	"portal.auth.unable.description": "Check that the host connection is available, then try again.",
	"portal.auth.originNotAllowed.title": "UAM is not configured for this platform",
	"portal.auth.originNotAllowed.description": "Contact your platform administrator to configure UAM access.",
	"portal.auth.noAccess.title": "No Access Assigned",
	"portal.auth.noAccess.description": "Your account does not have access to a UAM module.",
	"portal.auth.unavailable.title": "UAM is temporarily unavailable",
	"portal.auth.unavailable.description": "Please wait a moment and try again.",
	"portal.auth.reference": "Reference: {reference}",
	"portal.auth.retryConnection": "Retry connection",
	"portal.auth.retry": "Retry",
	"portal.auth.returnToDemoLogin": "Return to demo login",
	"portal.auth.sessionEnded": "Your session has ended. Choose an account to continue."
}, zt = {
	"portal.dashboard.title": "Dashboard",
	"portal.dashboard.subtitle": "Review active jobs and work that needs your attention.",
	"portal.dashboard.lastUpdated": "Last updated {time}",
	"portal.dashboard.notUpdated": "Not updated yet",
	"portal.dashboard.timezone": "Timezone: UTC+08:00",
	"portal.dashboard.refresh": "Refresh",
	"portal.dashboard.upload": "Upload New Job",
	"portal.dashboard.loading": "Loading dashboard",
	"portal.dashboard.loadErrorTitle": "Dashboard could not be loaded",
	"portal.dashboard.loadErrorMessage": "The job list is unavailable. Please try again.",
	"portal.dashboard.staleTitle": "Dashboard may be out of date",
	"portal.dashboard.staleMessage": "Last successful refresh was {time}.",
	"portal.dashboard.tryAgain": "Try again",
	"portal.dashboard.metric.needsAttention": "Needs Attention",
	"portal.dashboard.metric.inProgress": "In Progress",
	"portal.dashboard.metric.completedToday": "Completed Today",
	"portal.dashboard.metric.failedToday": "Failed Today",
	"portal.dashboard.metricsLabel": "Dashboard metrics",
	"portal.dashboard.workQueuesLabel": "Dashboard work queues",
	"portal.dashboard.attention.title": "Requires Attention",
	"portal.dashboard.attention.subtitle": "Highest priority first",
	"portal.dashboard.attention.empty": "All clear — no jobs require attention",
	"portal.dashboard.attention.jobFailed": "Job failed",
	"portal.dashboard.attention.validationFailed": "Validation failed",
	"portal.dashboard.attention.investigate": "Investigate",
	"portal.dashboard.attention.needsFix": "Needs Fix",
	"portal.dashboard.attention.awaitingReview": "Awaiting Review",
	"portal.dashboard.attention.viewFailure": "View failure",
	"portal.dashboard.attention.viewValidation": "View validation result",
	"portal.dashboard.attention.fixRecords": "Fix records",
	"portal.dashboard.attention.viewJob": "View job",
	"portal.dashboard.attention.also": "Also: {reasons}",
	"portal.dashboard.count.investigate": "{count} Investigate",
	"portal.dashboard.count.needsFix": "{count} Needs Fix",
	"portal.dashboard.count.awaitingReview": "{count} Awaiting Review",
	"portal.dashboard.count.records": "{count} records",
	"portal.dashboard.createdBy": "Created by {name}",
	"portal.dashboard.waiting": "Waiting {age}",
	"portal.dashboard.active.title": "Active Work",
	"portal.dashboard.active.subtitle": "Running without manual action",
	"portal.dashboard.active.empty": "No jobs are currently running",
	"portal.dashboard.phase.queued": "Queued",
	"portal.dashboard.phase.validating": "Validating",
	"portal.dashboard.phase.ready": "Ready to process",
	"portal.dashboard.phase.processing": "Processing",
	"portal.dashboard.progress": "{percent}% complete",
	"portal.dashboard.progressUnavailable": "Progress unavailable",
	"portal.dashboard.started": "Started {time} · Elapsed {age}",
	"portal.dashboard.recent.title": "Recent Jobs",
	"portal.dashboard.recent.caption": "Recent jobs",
	"portal.dashboard.recent.search": "Search",
	"portal.dashboard.recent.searchPlaceholder": "Search Job ID or file name",
	"portal.dashboard.recent.status": "Status",
	"portal.dashboard.recent.dateRange": "Date range",
	"portal.dashboard.recent.clear": "Clear filters",
	"portal.dashboard.recent.statusAll": "All statuses",
	"portal.dashboard.recent.statusInProgress": "In Progress",
	"portal.dashboard.recent.statusNeedsAttention": "Needs Attention",
	"portal.dashboard.recent.statusCompleted": "Completed",
	"portal.dashboard.recent.statusCompletedToday": "Completed Today",
	"portal.dashboard.recent.statusFailed": "Failed",
	"portal.dashboard.recent.statusFailedToday": "Failed Today",
	"portal.dashboard.recent.statusCancelled": "Cancelled",
	"portal.dashboard.recent.today": "Today",
	"portal.dashboard.recent.last7Days": "Last 7 days",
	"portal.dashboard.recent.last30Days": "Last 30 days",
	"portal.dashboard.recent.job": "Job ID / File name",
	"portal.dashboard.recent.createdBy": "Created by",
	"portal.dashboard.recent.records": "Records",
	"portal.dashboard.recent.lastUpdated": "Last updated",
	"portal.dashboard.recent.view": "View job",
	"portal.dashboard.recent.openRow": "Open job {jobId}",
	"portal.dashboard.recent.noJobs": "No jobs yet",
	"portal.dashboard.recent.noJobsDescription": "Upload a file to create the first job.",
	"portal.dashboard.recent.noMatches": "No jobs match these filters",
	"portal.dashboard.recent.noMatchesDescription": "Clear the filters to see more jobs.",
	"portal.dashboard.scope": "Showing jobs you submitted · Times shown in UTC+08:00 (Singapore)",
	"portal.dashboard.truncated": "Only the 1,000 most recent jobs are shown."
}, Bt = {
	"portal.jobDetails.title": "Job details",
	"portal.jobDetails.breadcrumb.label": "Breadcrumb",
	"portal.jobDetails.breadcrumb.dashboard": "Dashboard",
	"portal.jobDetails.breadcrumb.job": "Job {jobId}",
	"portal.jobDetails.header.jobId": "Job {jobId}",
	"portal.jobDetails.header.refresh": "Refresh",
	"portal.jobDetails.header.uploadAnother": "Upload another file",
	"portal.jobDetails.header.submitCorrections": "Submit corrections",
	"portal.jobDetails.header.submitCorrectionsCount": "Submit corrections ({count})",
	"portal.jobDetails.header.downloadIssues": "Download issues report",
	"portal.jobDetails.header.status": "Business status",
	"portal.jobDetails.header.submitted": "Submitted",
	"portal.jobDetails.header.dateSgt": "{date} (UTC+08:00)",
	"portal.jobDetails.header.submittedByLabel": "Submitted by",
	"portal.jobDetails.header.lastUpdatedLabel": "Last updated",
	"portal.jobDetails.header.connection": "Connection",
	"portal.jobDetails.header.liveUpdates": "Live updates active",
	"portal.jobDetails.header.updatesInterrupted": "Updates interrupted",
	"portal.jobDetails.header.reason": "Reason",
	"portal.jobDetails.header.processingNotice": "Processing — results may still change",
	"portal.jobDetails.tabs.label": "Job workspace",
	"portal.jobDetails.tabs.overview": "Overview",
	"portal.jobDetails.tabs.records": "Records",
	"portal.jobDetails.tabs.attention": "Attention",
	"portal.jobDetails.tabs.deleted": "Deleted",
	"portal.jobDetails.loading": "Loading job details…",
	"portal.jobDetails.notFound.title": "Job not found",
	"portal.jobDetails.notFound.description": "This job is unavailable or you no longer have access to it.",
	"portal.jobDetails.backDashboard": "Back to Dashboard",
	"portal.jobDetails.loadError.title": "Job details could not be loaded",
	"portal.jobDetails.loadError.message": "Try refreshing the job details.",
	"portal.jobDetails.overview.totalRecords": "Total Records",
	"portal.jobDetails.overview.resolved": "Resolved",
	"portal.jobDetails.overview.needsAttention": "Needs Attention",
	"portal.jobDetails.overview.inProgress": "In Progress",
	"portal.jobDetails.lifecycle.title": "Job progress",
	"portal.jobDetails.lifecycle.received": "Received",
	"portal.jobDetails.lifecycle.validating": "Validating",
	"portal.jobDetails.lifecycle.queued-for-delivery": "Queued for delivery",
	"portal.jobDetails.lifecycle.sending-to-cmp": "Sending to CMP",
	"portal.jobDetails.lifecycle.processing-in-cmp": "Processing in CMP",
	"portal.jobDetails.lifecycle.outcome": "Outcome",
	"portal.jobDetails.lifecycle.completed": "Completed",
	"portal.jobDetails.lifecycle.completed-with-issues": "Completed with issues",
	"portal.jobDetails.lifecycle.failed": "Failed",
	"portal.jobDetails.lifecycle.state.done": "Complete",
	"portal.jobDetails.lifecycle.state.current": "Current stage",
	"portal.jobDetails.lifecycle.state.upcoming": "Upcoming",
	"portal.jobDetails.lifecycle.state.failed": "Failed stage",
	"portal.jobDetails.breakdown.title": "Record breakdown",
	"portal.jobDetails.breakdown.pending": "Pending",
	"portal.jobDetails.breakdown.sent": "Sent",
	"portal.jobDetails.breakdown.resolved": "Resolved",
	"portal.jobDetails.breakdown.needsFix": "Needs Fix",
	"portal.jobDetails.breakdown.investigate": "Investigate",
	"portal.jobDetails.breakdown.awaitingReview": "Awaiting Review",
	"portal.jobDetails.breakdown.skipped": "Skipped",
	"portal.jobDetails.breakdown.sentToCorrection": "Sent to correction",
	"portal.jobDetails.breakdown.deleted": "Deleted",
	"portal.jobDetails.lineage.title": "Job lineage",
	"portal.jobDetails.lineage.original": "This is an original job.",
	"portal.jobDetails.lineage.source": "Source job",
	"portal.jobDetails.lineage.currentLabel": "Current job",
	"portal.jobDetails.lineage.correctedBy": "Corrected by",
	"portal.jobDetails.lineage.job": "Job {jobId}",
	"portal.jobDetails.failure.title": "Job failed",
	"portal.jobDetails.failure.stage": "Failed at {stage}",
	"portal.jobDetails.failure.fallback": "The job could not be completed.",
	"portal.jobDetails.failure.time": "Failed {date} (UTC+08:00)",
	"portal.jobDetails.records.title": "Records",
	"portal.jobDetails.records.caption": "Job records",
	"portal.jobDetails.records.stateFilter": "State",
	"portal.jobDetails.records.statusFilter": "Status",
	"portal.jobDetails.records.state.all": "All states",
	"portal.jobDetails.records.state.pending": "Pending",
	"portal.jobDetails.records.state.sent": "Sent",
	"portal.jobDetails.records.state.resolved": "Resolved",
	"portal.jobDetails.records.state.needs-fix": "Needs Fix",
	"portal.jobDetails.records.state.investigate": "Investigate",
	"portal.jobDetails.records.state.awaiting-review": "Awaiting Review",
	"portal.jobDetails.records.state.sentToCorrection": "Sent to correction",
	"portal.jobDetails.records.status.all": "All statuses",
	"portal.jobDetails.records.status.pending": "Pending",
	"portal.jobDetails.records.status.succeeded": "Succeeded",
	"portal.jobDetails.records.status.failed": "Failed",
	"portal.jobDetails.records.status.skipped": "Skipped",
	"portal.jobDetails.records.columns.row": "Row",
	"portal.jobDetails.records.columns.name": "Name",
	"portal.jobDetails.records.columns.idType": "ID type",
	"portal.jobDetails.records.columns.state": "State",
	"portal.jobDetails.records.columns.outcome": "Outcome",
	"portal.jobDetails.records.columns.issue": "Issue",
	"portal.jobDetails.records.columns.action": "Action",
	"portal.jobDetails.records.outcome.created": "Created",
	"portal.jobDetails.records.outcome.updated": "Updated",
	"portal.jobDetails.records.outcome.accepted": "Accepted",
	"portal.jobDetails.records.noIssue": "None",
	"portal.jobDetails.records.correctedBy": "Corrected by job {jobId}",
	"portal.jobDetails.records.view": "View record",
	"portal.jobDetails.records.rowLabel": "View record row {row}",
	"portal.jobDetails.records.loading": "Loading records…",
	"portal.jobDetails.records.error": "Records could not be loaded.",
	"portal.jobDetails.records.empty": "No records match these filters.",
	"portal.jobDetails.records.back": "Back to records",
	"portal.jobDetails.records.detailTitle": "Record #{row}",
	"portal.jobDetails.attention.filtersLabel": "Attention filters",
	"portal.jobDetails.attention.filter.all": "All Attention",
	"portal.jobDetails.attention.filter.needsFix": "Needs Fix",
	"portal.jobDetails.attention.filter.investigate": "Investigate",
	"portal.jobDetails.attention.filter.awaitingReview": "Awaiting Review",
	"portal.jobDetails.attention.caption": "Records needing attention",
	"portal.jobDetails.attention.columns.row": "Row",
	"portal.jobDetails.attention.columns.name": "Name",
	"portal.jobDetails.attention.columns.state": "State",
	"portal.jobDetails.attention.columns.reason": "Reason",
	"portal.jobDetails.attention.columns.action": "Action",
	"portal.jobDetails.attention.withCmp": "With CMP for review",
	"portal.jobDetails.attention.draftSaved": "Draft saved",
	"portal.jobDetails.attention.loading": "Loading attention records…",
	"portal.jobDetails.attention.error": "Attention records could not be loaded.",
	"portal.jobDetails.attention.empty": "No records need attention.",
	"portal.jobDetails.detail.backAttention": "Back to Attention",
	"portal.jobDetails.detail.loading": "Loading record detail…",
	"portal.jobDetails.detail.loadError": "Record detail could not be loaded.",
	"portal.jobDetails.detail.name": "Name",
	"portal.jobDetails.detail.state": "State",
	"portal.jobDetails.detail.reason": "Reason",
	"portal.jobDetails.detail.outcome": "Outcome",
	"portal.jobDetails.detail.safeEvidence": "Issue evidence",
	"portal.jobDetails.detail.issueFields": "Issue fields ({count})",
	"portal.jobDetails.detail.issueFieldsNone": "No specific field was flagged. The reason above applies to the whole record.",
	"portal.jobDetails.detail.original": "Original value",
	"portal.jobDetails.detail.proposed": "Proposed value",
	"portal.jobDetails.detail.notProvided": "Not provided",
	"portal.jobDetails.detail.status.unresolved": "Unresolved",
	"portal.jobDetails.detail.status.unsaved": "Unsaved change",
	"portal.jobDetails.detail.status.validated": "Draft validated",
	"portal.jobDetails.detail.status.error": "Validation error",
	"portal.jobDetails.detail.edit": "Edit draft",
	"portal.jobDetails.detail.save": "Save draft",
	"portal.jobDetails.detail.discard": "Discard changes",
	"portal.jobDetails.detail.saved": "Draft saved.",
	"portal.jobDetails.detail.saveError": "Draft could not be saved. Your changes are still here.",
	"portal.jobDetails.detail.conflictUnavailable": "This record needs a decision that isn't available yet.",
	"portal.jobDetails.detail.additional.title": "Additional changes",
	"portal.jobDetails.detail.additional.select": "Add another change",
	"portal.jobDetails.detail.additional.placeholder": "Select a field",
	"portal.jobDetails.detail.additional.add": "Add field",
	"portal.jobDetails.detail.additional.added": "Added by user",
	"portal.jobDetails.detail.additional.remove": "Remove change",
	"portal.jobDetails.detail.showAll": "Show all profile fields ({count})",
	"portal.jobDetails.detail.profileFields": "Profile fields",
	"portal.jobDetails.detail.group.identity": "Identity",
	"portal.jobDetails.detail.group.document": "Document",
	"portal.jobDetails.detail.group.contact": "Contact",
	"portal.jobDetails.detail.group.address": "Address",
	"portal.jobDetails.detail.leave.title": "Leave without saving?",
	"portal.jobDetails.detail.leave.description": "Your unsaved draft changes will be discarded.",
	"portal.jobDetails.detail.leave.confirm": "Leave and discard",
	"portal.jobDetails.detail.leave.cancel": "Keep editing",
	"portal.jobDetails.dismiss.action": "Dismiss record",
	"portal.jobDetails.dismiss.title": "Dismiss this record?",
	"portal.jobDetails.dismiss.description": "The record will move to Deleted and can be restored later.",
	"portal.jobDetails.dismiss.confirm": "Dismiss record",
	"portal.jobDetails.dismiss.cancel": "Keep record",
	"portal.jobDetails.dismiss.error": "The record could not be dismissed.",
	"portal.jobDetails.deleted.caption": "Dismissed records",
	"portal.jobDetails.deleted.columns.row": "Row",
	"portal.jobDetails.deleted.columns.name": "Name",
	"portal.jobDetails.deleted.columns.state": "Original state",
	"portal.jobDetails.deleted.columns.reason": "Issue",
	"portal.jobDetails.deleted.columns.by": "Dismissed by",
	"portal.jobDetails.deleted.columns.at": "Dismissed at",
	"portal.jobDetails.deleted.columns.action": "Action",
	"portal.jobDetails.deleted.dateSgt": "{date} (UTC+08:00)",
	"portal.jobDetails.deleted.restore": "Restore",
	"portal.jobDetails.deleted.loading": "Loading deleted records…",
	"portal.jobDetails.deleted.error": "Deleted records could not be loaded.",
	"portal.jobDetails.deleted.empty": "No dismissed records.",
	"portal.jobDetails.deleted.restoreError": "The record could not be restored.",
	"portal.jobDetails.submit.title": "Submit corrections",
	"portal.jobDetails.submit.description": "Choose saved corrections to create a new correction job.",
	"portal.jobDetails.submit.close": "Close submit corrections",
	"portal.jobDetails.submit.loading": "Loading correction preview…",
	"portal.jobDetails.submit.loadError": "Correction preview could not be loaded.",
	"portal.jobDetails.submit.error": "Corrections could not be submitted.",
	"portal.jobDetails.submit.row": "Row {row}",
	"portal.jobDetails.submit.summary": "Issue corrections: {changed} · Additional changes: {added}",
	"portal.jobDetails.submit.notEligible": "This record is not eligible to submit.",
	"portal.jobDetails.submit.investigateAck": "I investigated this record and confirm it should be resubmitted.",
	"portal.jobDetails.submit.cancel": "Cancel",
	"portal.jobDetails.submit.confirm": "Submit corrections ({count})",
	"portal.jobDetails.report.error": "Issues report could not be downloaded."
}, Vt = {
	"portal.login.subtitle": "UAM Standalone Demo",
	"portal.login.title": "Choose a demo account",
	"portal.login.description": "Role permissions arrive in the next phase. In this demo every account can use Dashboard, Upload, Job Details and Audit History, and sees only the jobs it submitted.",
	"portal.login.notice.sessionEnded": "Your session has ended. Choose an account to continue.",
	"portal.login.loading": "Loading demo accounts…",
	"portal.login.empty": "No demo accounts are available.",
	"portal.login.accountsLabel": "Demo accounts",
	"portal.login.signingIn": "Signing in…"
}, Ht = {
	"portal.shell.nav.dashboard": "Dashboard",
	"portal.shell.nav.upload": "Upload",
	"portal.shell.nav.auditHistory": "Audit History",
	"portal.shell.nav.rulesSetting": "Rules Setting",
	"portal.shell.nextPhase.title": "Coming in the next phase",
	"portal.shell.connecting": "Connecting to UAM…",
	"portal.shell.connectionFailed": "Unable to connect to UAM",
	"portal.shell.sessionEnded": "Your UAM session has ended"
}, z = {
	"portal.ui.pagination.label": "Pagination",
	"portal.ui.pagination.previous": "Previous",
	"portal.ui.pagination.next": "Next",
	"portal.ui.pagination.range": "{start}–{end} of {total}",
	"portal.ui.retry": "Retry"
}, Ut = {
	"portal.upload.title": "Upload",
	"portal.upload.subtitle": "Create one bulk job from one XLSX or CSV file.",
	"portal.upload.form.title": "Upload file and details",
	"portal.upload.config.loading": "Loading upload settings…",
	"portal.upload.config.error": "Upload settings could not be loaded.",
	"portal.upload.file.drop": "Drop an XLSX or CSV file here",
	"portal.upload.file.browse": "or press Enter or Space to browse",
	"portal.upload.file.replace": "Replace",
	"portal.upload.file.remove": "Remove",
	"portal.upload.file.unknownFormat": "Unknown format",
	"portal.upload.file.limit": "{format} — up to {maxBytes} or {maxRows} rows",
	"portal.upload.source.label": "Source System",
	"portal.upload.source.description": "Select the system that produced this file.",
	"portal.upload.source.placeholder": "Select a source system",
	"portal.upload.reason.label": "Reason",
	"portal.upload.reason.description": "Explain why this bulk update is needed.",
	"portal.upload.validation.fileRequired": "Select a file to upload.",
	"portal.upload.validation.fileType": "That file type isn't supported. Upload an XLSX or CSV file.",
	"portal.upload.validation.fileSize": "This file is larger than the {maxBytes} limit.",
	"portal.upload.validation.sourceRequired": "Select a Source System.",
	"portal.upload.validation.reasonRequired": "Enter a reason for this upload.",
	"portal.upload.validation.reasonTooLong": "Reason must be 500 characters or fewer.",
	"portal.upload.summary.title": "Upload Summary",
	"portal.upload.summary.file": "File",
	"portal.upload.summary.size": "Size",
	"portal.upload.summary.format": "Format",
	"portal.upload.summary.source": "Source System",
	"portal.upload.summary.reason": "Reason",
	"portal.upload.summary.reasonCount": "{count} characters",
	"portal.upload.summary.empty": "Not selected",
	"portal.upload.submit": "Submit upload",
	"portal.upload.state.uploading": "Uploading — {percent}%",
	"portal.upload.state.finalising": "Finalising — checking the file and creating the job",
	"portal.upload.state.submitted": "Submitted",
	"portal.upload.state.jobId": "Job ID: {jobId}",
	"portal.upload.state.opening": "Opening job details…",
	"portal.upload.state.openNow": "Open job details now",
	"portal.upload.state.duplicate": "This file was already submitted",
	"portal.upload.state.openExisting": "Open existing job",
	"portal.upload.state.chooseAnother": "Choose another file",
	"portal.upload.state.failed": "Upload failed",
	"portal.upload.state.reference": "Reference ID: {reference}",
	"portal.upload.state.unknown": "Submission status unknown",
	"portal.upload.state.unknownBody": "We couldn't confirm whether the job was created.",
	"portal.upload.state.goDashboard": "Go to Dashboard"
};
Object.freeze({
	ui: z,
	shell: Ht,
	appShell: It,
	auth: Rt,
	login: Vt,
	dashboard: zt,
	upload: Ut,
	jobDetails: Bt,
	auditHistory: Lt
});
var Wt = Object.freeze({
	...z,
	...Ht,
	...It,
	...Rt,
	...Vt,
	...zt,
	...Ut,
	...Bt,
	...Lt
}), Gt = Object.freeze({
	...Ft,
	...Wt
}), Kt = { "en-SG": Gt };
function qt(e) {
	return Kt[e] ?? Gt;
}
function B(e, t, n = {}) {
	return Jt(qt(e)[t] ?? t, n);
}
function Jt(e, t) {
	return e.replace(/\{(\w+)\}/g, (e, n) => {
		let r = t[n];
		return r === void 0 ? e : String(r);
	});
}
function Yt(e, t) {
	let n = `error.${t.code}`;
	return n in qt(e) ? B(e, n, t.params ?? {}) : t.message;
}
var Xt = [
	"bytes",
	"KB",
	"MB",
	"GB"
];
function Zt(e) {
	let t = e, n = 0;
	for (; t >= 1024 && n < Xt.length - 1;) t /= 1024, n += 1;
	let r = n === 0 ? t : Math.round(t), i = Xt[n];
	return i ? `${V(r)} ${i}` : `${V(r)} bytes`;
}
function V(e) {
	return new Intl.NumberFormat("en-SG").format(e);
}
//#endregion
//#region src/hooks/useUpload.ts
function Qt({ client: e, locale: t, onSubmitted: n }) {
	let [r, i] = (0, c.useState)("idle"), [a, o] = (0, c.useState)(null), [s, l] = (0, c.useState)(null), u = (0, c.useRef)(null), d = (0, c.useRef)(!0);
	return (0, c.useEffect)(() => (d.current = !0, () => {
		d.current = !1, u.current?.abort(), u.current = null;
	}), []), {
		status: r,
		progress: a,
		failure: s,
		submit: (0, c.useCallback)((r, a, s) => {
			u.current?.abort();
			let c = new AbortController();
			u.current = c, i("uploading"), l(null), o(null);
			let f = () => d.current && !c.signal.aborted && u.current === c;
			e.createBulkJobWithProgress(r, a, s, {
				signal: c.signal,
				onProgress: (e) => {
					f() && o(e);
				}
			}).then((e) => {
				f() && (u.current = null, i("submitted"), n(e));
			}).catch((e) => {
				if (f()) {
					if (u.current = null, o(null), e instanceof R && e.status === 401) {
						i("idle"), l(null);
						return;
					}
					i("failed"), l($t(e, t));
				}
			});
		}, [
			e,
			t,
			n
		]),
		cancel: (0, c.useCallback)(() => {
			u.current?.abort(), u.current = null, i("idle"), o(null), l(null);
		}, [])
	};
}
function $t(e, t) {
	if (!(e instanceof R)) return { message: B(t, "error.INTERNAL_ERROR") };
	let n = en(e), r = Yt(t, {
		code: e.envelope.code,
		message: e.envelope.message,
		params: n
	});
	if (e.envelope.code === "DUPLICATE_UPLOAD") {
		let n = e.envelope.params?.existingJobId;
		return typeof n != "string" || n === "" ? { message: r } : {
			message: r,
			existingJobId: n,
			actionLabel: B(t, "error.DUPLICATE_UPLOAD.action", { existingJobId: n })
		};
	}
	return e.envelope.code === "INTERNAL_ERROR" ? {
		message: r,
		traceId: e.envelope.traceId,
		actionLabel: B(t, "error.retry")
	} : { message: r };
}
function en(e) {
	let t = {};
	for (let [n, r] of Object.entries(e.envelope.params ?? {})) (typeof r == "string" || typeof r == "number" || r === void 0) && (t[n] = r);
	return e.envelope.code === "FILE_TOO_LARGE" && (t.actualBytes = tn(e.envelope.params?.actualBytes, Zt), t.maxBytes = tn(e.envelope.params?.maxBytes, Zt)), e.envelope.code === "TOO_MANY_ROWS" && (t.maxRows = tn(e.envelope.params?.maxRows, V)), t;
}
function tn(e, t) {
	return typeof e == "number" && Number.isFinite(e) && e >= 0 ? t(e) : void 0;
}
//#endregion
//#region node_modules/react/cjs/react-jsx-runtime.production.min.js
var nn = /* @__PURE__ */ e(((e) => {
	var t = n(), r = Symbol.for("react.element"), i = Symbol.for("react.fragment"), a = Object.prototype.hasOwnProperty, o = t.__SECRET_INTERNALS_DO_NOT_USE_OR_YOU_WILL_BE_FIRED.ReactCurrentOwner, s = {
		key: !0,
		ref: !0,
		__self: !0,
		__source: !0
	};
	function c(e, t, n) {
		var i, c = {}, l = null, u = null;
		for (i in n !== void 0 && (l = "" + n), t.key !== void 0 && (l = "" + t.key), t.ref !== void 0 && (u = t.ref), t) a.call(t, i) && !s.hasOwnProperty(i) && (c[i] = t[i]);
		if (e && e.defaultProps) for (i in t = e.defaultProps, t) c[i] === void 0 && (c[i] = t[i]);
		return {
			$$typeof: r,
			type: e,
			key: l,
			ref: u,
			props: c,
			_owner: o.current
		};
	}
	e.Fragment = i, e.jsx = c, e.jsxs = c;
})), H = (/* @__PURE__ */ e(((e, t) => {
	t.exports = nn();
})))();
function rn({ label: e, detail: t }) {
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "uam-loading",
		children: [/* @__PURE__ */ (0, H.jsx)("p", {
			className: "uam-loading-label",
			children: e
		}), t === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("p", {
			className: "uam-loading-detail",
			children: t
		})]
	});
}
function an({ message: e }) {
	return /* @__PURE__ */ (0, H.jsx)("p", {
		className: "uam-empty",
		children: e
	});
}
function on({ message: e, traceId: t, actionLabel: n, onAction: r }) {
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "uam-error",
		role: "alert",
		children: [
			/* @__PURE__ */ (0, H.jsx)("p", { children: e }),
			t === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("p", {
				className: "uam-trace",
				children: t
			}),
			n === void 0 || r === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("button", {
				type: "button",
				onClick: r,
				children: n
			})
		]
	});
}
//#endregion
//#region src/ui/DataTable.tsx
function sn({ caption: e, columns: t, rows: n }) {
	return /* @__PURE__ */ (0, H.jsx)("div", {
		className: "uam-tablewrap",
		children: /* @__PURE__ */ (0, H.jsxs)("table", {
			className: "uam-table",
			children: [
				/* @__PURE__ */ (0, H.jsx)("caption", { children: e }),
				/* @__PURE__ */ (0, H.jsx)("thead", { children: /* @__PURE__ */ (0, H.jsx)("tr", { children: t.map((e) => /* @__PURE__ */ (0, H.jsx)("th", {
					scope: "col",
					children: e.visuallyHidden ? /* @__PURE__ */ (0, H.jsx)("span", {
						className: "uam-visually-hidden",
						children: e.label
					}) : e.label
				}, e.key)) }) }),
				/* @__PURE__ */ (0, H.jsx)("tbody", { children: n.map((e) => /* @__PURE__ */ (0, H.jsxs)(c.Fragment, { children: [
					/* @__PURE__ */ (0, H.jsx)("tr", {
						"data-tone": e.tone,
						children: e.cells.map((e, n) => /* @__PURE__ */ (0, H.jsx)("td", { children: e }, t[n]?.key ?? String(n)))
					}),
					e.expansion === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("tr", {
						"data-tone": e.tone,
						className: "uam-expansion",
						children: /* @__PURE__ */ (0, H.jsx)("td", {
							colSpan: t.length,
							children: e.expansion
						})
					}),
					e.detail === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("tr", {
						id: e.id,
						className: "uam-detailrow",
						children: /* @__PURE__ */ (0, H.jsx)("td", {
							colSpan: t.length,
							children: e.detail
						})
					})
				] }, e.id)) })
			]
		})
	});
}
//#endregion
//#region src/ui/LiveRegion.tsx
function cn({ message: e }) {
	return /* @__PURE__ */ (0, H.jsx)("div", {
		className: "uam-live",
		"aria-live": "polite",
		role: "status",
		children: e
	});
}
//#endregion
//#region src/ui/Pagination.tsx
function ln({ page: e, pageSize: t, total: n, locale: r, onPage: i }) {
	let a = Math.max(1, Math.ceil(n / t));
	return a <= 1 ? null : /* @__PURE__ */ (0, H.jsxs)("nav", {
		className: "uam-pagination",
		"aria-label": B(r, "page.of", {
			page: e,
			pages: a
		}),
		children: [
			/* @__PURE__ */ (0, H.jsx)("button", {
				type: "button",
				"data-action": "previous",
				disabled: e <= 1,
				onClick: () => {
					i(e - 1);
				},
				children: B(r, "page.previous")
			}),
			/* @__PURE__ */ (0, H.jsx)("span", { children: B(r, "page.of", {
				page: e,
				pages: a
			}) }),
			/* @__PURE__ */ (0, H.jsx)("button", {
				type: "button",
				"data-action": "next",
				disabled: e >= a,
				onClick: () => {
					i(e + 1);
				},
				children: B(r, "page.next")
			})
		]
	});
}
//#endregion
//#region src/ui/StatusBadge.tsx
function un({ tone: e, label: t }) {
	return /* @__PURE__ */ (0, H.jsx)("span", {
		className: "uam-badge",
		"data-tone": e,
		children: t
	});
}
//#endregion
//#region src/views/job-status-tone.ts
var dn = {
	RECEIVED: "wait",
	VALIDATING: "wait",
	VALIDATION_FAILED: "bad",
	READY: "wait",
	PROCESSING: "wait",
	COMPLETED: "ok",
	COMPLETED_WITH_ERRORS: "bad",
	FAILED: "bad",
	CANCELLED: "neutral"
}, fn = {
	PENDING: "wait",
	SENT: "wait",
	RESOLVED: "ok",
	NEEDS_FIX: "wait",
	AWAITING_REVIEW: "wait",
	INVESTIGATE: "bad",
	DISMISSED: "neutral",
	UNKNOWN: "neutral"
}, pn = [
	"ALL",
	"PROCESSING",
	"COMPLETED",
	"FAILED"
], mn = {
	ALL: "results.tab.all",
	PROCESSING: "jobStatus.PROCESSING",
	COMPLETED: "jobStatus.COMPLETED",
	FAILED: "jobStatus.FAILED"
};
function hn(e, t) {
	let { counts: n, status: r } = t;
	return r === "VALIDATION_FAILED" ? /* @__PURE__ */ (0, H.jsx)("span", {
		className: "uam-muted",
		children: B(e, "dashboard.result.nothing")
	}) : !jt.includes(r) && n.pending !== null ? /* @__PURE__ */ (0, H.jsx)("span", {
		className: "uam-muted",
		children: B(e, "dashboard.result.progress", {
			done: V(n.total - n.pending),
			total: V(n.total)
		})
	}) : n.failed !== null && n.failed > 0 && n.succeeded !== null ? /* @__PURE__ */ (0, H.jsx)("span", {
		className: "uam-tally-bad",
		children: B(e, "dashboard.result.mixed", {
			ok: V(n.succeeded),
			bad: V(n.failed)
		})
	}) : n.failed === 0 && n.succeeded !== null ? /* @__PURE__ */ (0, H.jsx)("span", {
		className: "uam-tally-ok",
		children: B(e, "dashboard.result.succeeded", { n: V(n.succeeded) })
	}) : /* @__PURE__ */ (0, H.jsx)("span", {
		className: "uam-muted",
		children: B(e, "results.count.unknown")
	});
}
function gn() {
	return /* @__PURE__ */ (0, H.jsx)("svg", {
		className: "uam-fileglyph",
		viewBox: "0 0 16 16",
		"aria-hidden": "true",
		focusable: "false",
		children: /* @__PURE__ */ (0, H.jsx)("path", {
			d: "M3 1.5h6l4 4v9H3zM9 1.5v4h4M5.5 9h5M5.5 11.5h5",
			fill: "none",
			stroke: "currentColor"
		})
	});
}
function _n({ locale: e, jobs: t, error: n, traceId: r, polling: i, filter: a, page: o, onFilter: s, onPage: c, onOpenJob: l, onUpload: u, onRetry: d }) {
	let f = [
		{
			key: "file",
			label: B(e, "dashboard.column.file")
		},
		{
			key: "status",
			label: B(e, "results.header.status")
		},
		{
			key: "submitted",
			label: B(e, "dashboard.column.submitted")
		},
		{
			key: "result",
			label: B(e, "dashboard.column.result")
		}
	], p = i ? B(e, "dashboard.refreshing") : "", m = t === null ? [] : t.items.map((t) => ({
		id: t.jobId,
		...t.status === "VALIDATION_FAILED" || t.status === "FAILED" ? { tone: "bad" } : {},
		cells: [
			/* @__PURE__ */ (0, H.jsxs)("button", {
				type: "button",
				className: "uam-jobopen",
				"aria-label": B(e, "dashboard.open", { fileName: t.fileName }),
				onClick: () => {
					l(t.jobId);
				},
				children: [gn(), t.fileName]
			}, "file"),
			/* @__PURE__ */ (0, H.jsx)(un, {
				tone: dn[t.status],
				label: B(e, `jobStatus.${t.status}`)
			}, "status"),
			/* @__PURE__ */ (0, H.jsxs)("span", {
				className: "uam-submission",
				children: [/* @__PURE__ */ (0, H.jsx)("time", {
					className: "uam-when",
					dateTime: t.submittedAt,
					children: t.submittedAt
				}), /* @__PURE__ */ (0, H.jsxs)("span", {
					className: "uam-submitter",
					children: [
						B(e, "results.header.submittedBy"),
						" ",
						t.submittedBy
					]
				})]
			}, "submitted"),
			hn(e, t)
		]
	}));
	return /* @__PURE__ */ (0, H.jsxs)("section", {
		className: "uam-dashboard",
		children: [
			/* @__PURE__ */ (0, H.jsx)(cn, { message: p }),
			/* @__PURE__ */ (0, H.jsxs)("div", {
				className: "uam-viewbar",
				children: [/* @__PURE__ */ (0, H.jsx)("h2", { children: B(e, "dashboard.heading") }), /* @__PURE__ */ (0, H.jsx)("button", {
					type: "button",
					className: "uam-primary",
					onClick: u,
					children: B(e, "dashboard.upload")
				})]
			}),
			n === null ? null : /* @__PURE__ */ (0, H.jsx)(on, {
				message: n,
				...r === void 0 ? {} : { traceId: r },
				actionLabel: B(e, "error.retry"),
				onAction: d
			}),
			/* @__PURE__ */ (0, H.jsx)("div", {
				className: "uam-tabs",
				role: "group",
				"aria-label": B(e, "dashboard.filter.label"),
				children: pn.map((t) => /* @__PURE__ */ (0, H.jsx)("button", {
					type: "button",
					className: "uam-tab",
					"data-on": t === a ? "true" : void 0,
					"aria-pressed": t === a,
					onClick: () => {
						s(t);
					},
					children: B(e, mn[t])
				}, t))
			}),
			t === null ? /* @__PURE__ */ (0, H.jsx)(rn, { label: B(e, "results.loading") }) : t.items.length === 0 ? /* @__PURE__ */ (0, H.jsx)(an, { message: B(e, a === "ALL" ? "dashboard.empty" : "dashboard.emptyFiltered") }) : /* @__PURE__ */ (0, H.jsx)(sn, {
				caption: B(e, "dashboard.heading"),
				columns: f,
				rows: m
			}),
			/* @__PURE__ */ (0, H.jsxs)("div", {
				className: "uam-viewbar",
				children: [/* @__PURE__ */ (0, H.jsx)(ln, {
					page: o,
					pageSize: t?.pageSize ?? 20,
					total: t?.total ?? 0,
					locale: e,
					onPage: c
				}), i ? /* @__PURE__ */ (0, H.jsx)("span", {
					className: "uam-refreshing",
					"aria-hidden": "true",
					children: p
				}) : null]
			})
		]
	});
}
//#endregion
//#region src/ui/Dialog.tsx
var vn = [
	"a[href]",
	"area[href]",
	"button:not([disabled])",
	"input:not([disabled]):not([type=\"hidden\"])",
	"select:not([disabled])",
	"textarea:not([disabled])",
	"[contenteditable=\"true\"]",
	"[tabindex]:not([tabindex=\"-1\"])"
].join(",");
function yn(e) {
	return [...e.querySelectorAll(vn)].filter((e) => e.tabIndex >= 0 && !e.matches(":disabled") && e.closest("[hidden]") === null);
}
function bn(e) {
	let t = e.getRootNode(), n = t instanceof Document || t instanceof ShadowRoot ? t.activeElement : null;
	return n instanceof HTMLElement ? n : null;
}
function xn({ title: e, description: t, closeLabel: n, initialFocusSelector: r, busy: i = !1, onClose: a, children: o }) {
	let s = (0, c.useId)(), l = (0, c.useRef)(null);
	(0, c.useEffect)(() => {
		let e = l.current, t = e === null ? null : bn(e);
		return e !== null && ((r === void 0 ? null : e.querySelector(r)) ?? yn(e)[0] ?? e).focus(), () => {
			t?.isConnected === !0 && t.focus();
		};
	}, [r]);
	function u(e) {
		if (e.key === "Escape") {
			i || (e.preventDefault(), a());
			return;
		}
		if (e.key !== "Tab") return;
		let t = l.current;
		if (t === null) return;
		let n = yn(t), r = n[0], o = n.at(-1);
		if (r === void 0 || o === void 0) {
			e.preventDefault(), t.focus();
			return;
		}
		let s = bn(t);
		e.shiftKey && s === r ? (e.preventDefault(), o.focus()) : !e.shiftKey && s === o && (e.preventDefault(), r.focus());
	}
	return /* @__PURE__ */ (0, H.jsx)("div", {
		className: "uam-dialog-backdrop",
		children: /* @__PURE__ */ (0, H.jsxs)("div", {
			ref: l,
			className: "uam-dialog",
			role: "dialog",
			"aria-modal": "true",
			"aria-labelledby": s,
			tabIndex: -1,
			onKeyDown: u,
			children: [/* @__PURE__ */ (0, H.jsxs)("header", {
				className: "uam-dialog-header",
				children: [/* @__PURE__ */ (0, H.jsxs)("div", { children: [/* @__PURE__ */ (0, H.jsx)("h2", {
					id: s,
					children: e
				}), t === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("p", { children: t })] }), n === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("button", {
					type: "button",
					className: "uam-dialog-close",
					"data-action": "close-dialog",
					"aria-label": n,
					disabled: i,
					onClick: a,
					children: /* @__PURE__ */ (0, H.jsx)("span", {
						"aria-hidden": "true",
						children: "×"
					})
				})]
			}), o]
		})
	});
}
//#endregion
//#region src/views/SubmitCorrectionsDialog.tsx
var Sn = {
	UNANSWERED_CONFLICT: "corrections.submit.hold.UNANSWERED_CONFLICT",
	FIELD_ISSUES: "corrections.submit.hold.FIELD_ISSUES",
	INVESTIGATE_STATE: "corrections.submit.hold.INVESTIGATE_STATE"
};
function Cn(e) {
	return new Set(e.items.filter((e) => e.defaultSelected).map((e) => e.rowNumber));
}
function wn({ locale: e = "en-SG", preview: t, busy: n, refreshing: r, errorMessage: i, duplicateJobId: a, onSubmit: o, onClose: s, onOpenDuplicateJob: l }) {
	let [u, d] = (0, c.useState)(() => Cn(t));
	(0, c.useEffect)(() => {
		d(Cn(t));
	}, [t]);
	let f = t.items.filter((e) => e.holdReasons.length > 0).length, p = t.items.length - f, m = u.size === 0 || n || r;
	function h(e) {
		d((t) => {
			let n = new Set(t);
			return n.has(e) ? n.delete(e) : n.add(e), n;
		});
	}
	function g(e) {
		e.preventDefault(), !m && o([...u].sort((e, t) => e - t));
	}
	return /* @__PURE__ */ (0, H.jsx)(xn, {
		title: B(e, "corrections.submit.title"),
		description: B(e, "corrections.submit.description"),
		closeLabel: B(e, "corrections.submit.close"),
		initialFocusSelector: "[data-correction-row] input",
		busy: n,
		onClose: s,
		children: /* @__PURE__ */ (0, H.jsxs)("form", {
			className: "uam-corrections-dialog",
			onSubmit: g,
			children: [
				/* @__PURE__ */ (0, H.jsxs)("div", {
					className: "uam-corrections-dialog-summary",
					"data-corrections-summary": !0,
					children: [
						/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "corrections.submit.reviewed", { count: V(t.items.length) }) }),
						/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "corrections.submit.ready", { count: V(p) }) }),
						/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "corrections.submit.held", { count: V(f) }) })
					]
				}),
				r ? /* @__PURE__ */ (0, H.jsx)("p", {
					role: "status",
					children: B(e, "corrections.submit.refreshing")
				}) : null,
				i === null ? null : /* @__PURE__ */ (0, H.jsx)("p", {
					role: "alert",
					children: i
				}),
				a === null ? null : /* @__PURE__ */ (0, H.jsx)("button", {
					type: "button",
					"data-action": "open-duplicate-job",
					disabled: n,
					onClick: () => {
						l(a);
					},
					children: B(e, "corrections.submit.duplicateAction", { existingJobId: a })
				}),
				/* @__PURE__ */ (0, H.jsx)("ul", {
					className: "uam-corrections-list",
					children: t.items.map((t) => /* @__PURE__ */ (0, H.jsxs)("li", {
						"data-correction-row": t.rowNumber,
						children: [
							/* @__PURE__ */ (0, H.jsxs)("label", { children: [
								/* @__PURE__ */ (0, H.jsx)("input", {
									type: "checkbox",
									"data-row-number": t.rowNumber,
									checked: u.has(t.rowNumber),
									disabled: n || r,
									onChange: () => {
										h(t.rowNumber);
									}
								}),
								/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "corrections.submit.row", { row: V(t.rowNumber) }) }),
								/* @__PURE__ */ (0, H.jsx)("strong", { children: t.displayName === "" ? B(e, "results.row.unnamed", { row: V(t.rowNumber) }) : t.displayName })
							] }),
							/* @__PURE__ */ (0, H.jsx)(un, {
								tone: fn[t.state],
								label: B(e, `state.${t.state}`)
							}),
							/* @__PURE__ */ (0, H.jsxs)("p", {
								className: "uam-corrections-summary",
								children: [
									/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "corrections.submit.changed", { count: V(t.summary.changed) }) }),
									/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "corrections.submit.cleared", { count: V(t.summary.cleared) }) }),
									/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "corrections.submit.added", { count: V(t.summary.added) }) })
								]
							}),
							t.holdReasons.map((t) => /* @__PURE__ */ (0, H.jsx)("p", {
								className: "uam-corrections-hold",
								children: B(e, Sn[t])
							}, t))
						]
					}, t.rowNumber))
				}),
				/* @__PURE__ */ (0, H.jsxs)("footer", {
					className: "uam-corrections-footer",
					"data-corrections-footer": !0,
					children: [/* @__PURE__ */ (0, H.jsxs)("div", {
						className: "uam-corrections-footer-summary",
						children: [/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "corrections.submit.selected", {
							selected: V(u.size),
							total: V(t.items.length)
						}) }), /* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "corrections.submit.held", { count: V(f) }) })]
					}), /* @__PURE__ */ (0, H.jsxs)("div", {
						className: "uam-corrections-actions",
						children: [/* @__PURE__ */ (0, H.jsx)("button", {
							type: "button",
							"data-action": "close-corrections",
							disabled: n,
							onClick: s,
							children: B(e, "corrections.submit.cancel")
						}), /* @__PURE__ */ (0, H.jsx)("button", {
							type: "submit",
							"data-action": "submit-corrections",
							disabled: m,
							children: n ? B(e, "corrections.submit.sending") : B(e, "corrections.submit.send", { count: V(u.size) })
						})]
					})]
				})
			]
		})
	});
}
//#endregion
//#region src/views/needs-fix-reducer.ts
function Tn(e, t) {
	if (t.kind === "LOAD") {
		let e = t.record.editor, n = {}, r = {};
		for (let e of t.record.conflicts) {
			for (let t of e.candidates) On(n, t.candidateId, "KEEP");
			On(r, e.conflictId, e.candidates.find((e) => e.preferred)?.candidateId ?? null);
		}
		return {
			rowNumber: t.record.rowNumber,
			values: {
				...e.values,
				...t.record.savedValues ?? {}
			},
			original: { ...e.values },
			decisions: n,
			preferred: r
		};
	}
	if (e === null) throw Error("A Needs Fix record must be loaded before it can be edited.");
	switch (t.kind) {
		case "SET_FIELD": return {
			...e,
			values: {
				...e.values,
				[t.key]: t.value
			}
		};
		case "SET_DECISION": {
			let n = t.action === "REMOVE" && Dn(e.preferred, t.conflictId) === t.candidateId;
			return {
				...e,
				decisions: {
					...e.decisions,
					[t.candidateId]: t.action
				},
				preferred: n ? {
					...e.preferred,
					[t.conflictId]: null
				} : e.preferred
			};
		}
		case "SET_PREFERRED": return {
			...e,
			preferred: {
				...e.preferred,
				[t.conflictId]: t.candidateId
			}
		};
	}
}
function En(e, t) {
	return {
		values: Object.fromEntries(Object.entries(e.values).filter(([t, n]) => n !== e.original[t] && (t !== "documentNumber" || n.trim() !== ""))),
		resolutions: t.map((t) => {
			let n = Dn(e.preferred, t.conflictId);
			if (n === void 0) throw Error("Missing preferred value for conflict.");
			return {
				conflictId: t.conflictId,
				decisions: t.candidates.map((t) => {
					let n = Dn(e.decisions, t.candidateId);
					if (n === void 0) throw Error("Missing decision for conflict candidate.");
					return {
						candidateId: t.candidateId,
						action: n
					};
				}),
				preferredCandidateId: n
			};
		})
	};
}
function Dn(e, t) {
	return Object.prototype.hasOwnProperty.call(e, t) ? e[t] : void 0;
}
function On(e, t, n) {
	Object.defineProperty(e, t, {
		value: n,
		enumerable: !0,
		configurable: !0,
		writable: !0
	});
}
//#endregion
//#region src/views/NeedsFixPanel.tsx
var kn = [
	{
		family: "IDENTITY",
		labelKey: "needsFix.group.identity",
		fields: [
			"fullLegalName",
			"dateOfBirth",
			"nationalities",
			"countryOfResidence"
		]
	},
	{
		family: "IDENTIFICATION_DOCUMENT",
		labelKey: "needsFix.group.document",
		fields: [
			"documentType",
			"documentNumber",
			"issuingCountry",
			"issueDate",
			"expiryDate",
			"documentStatus"
		]
	},
	{
		family: "EMAIL",
		labelKey: "needsFix.group.email",
		fields: [
			"emailAddress",
			"emailType",
			"emailPreferred",
			"emailVerified"
		]
	},
	{
		family: "MOBILE",
		labelKey: "needsFix.group.mobile",
		fields: [
			"countryCallingCode",
			"mobileNumber",
			"phoneType",
			"mobilePreferred",
			"mobileVerified"
		]
	},
	{
		family: "ADDRESS",
		labelKey: "needsFix.group.address",
		fields: [
			"addressType",
			"addressLine1",
			"addressLine2",
			"building",
			"unit",
			"city",
			"stateProvince",
			"postalCode",
			"countryCode",
			"effectiveFrom",
			"effectiveTo"
		]
	}
], An = /* @__PURE__ */ new Set([
	"dateOfBirth",
	"issueDate",
	"expiryDate",
	"effectiveFrom",
	"effectiveTo"
]), jn = /* @__PURE__ */ new Set([
	"countryOfResidence",
	"issuingCountry",
	"countryCode"
]), Mn = {
	IDENTITY: "fullLegalName",
	IDENTIFICATION_DOCUMENT: "documentNumber",
	EMAIL: "emailAddress",
	MOBILE: "mobileNumber",
	ADDRESS: "addressLine1"
}, Nn = {
	IDENTITY: "identityType",
	IDENTIFICATION_DOCUMENT: "documentType",
	EMAIL: "emailType",
	MOBILE: "phoneType",
	ADDRESS: "addressType"
};
function Pn(e, t) {
	return e === "documentType" ? t.map(({ idType: e, label: t }) => ({
		value: e,
		label: t
	})) : (e === "documentStatus" ? u : e === "emailType" ? d : e === "phoneType" ? f : e === "addressType" ? p : [
		"emailPreferred",
		"emailVerified",
		"mobilePreferred",
		"mobileVerified"
	].includes(e) ? m : null)?.map((e) => ({
		value: e,
		labelKey: `needsFix.option.${e}`
	})) ?? null;
}
function Fn(e) {
	let t = /^(\d{4})-(\d{2})-(\d{2})$/u.exec(e);
	if (t === null) return !1;
	let n = new Date(Date.UTC(Number(t[1]), Number(t[2]) - 1, Number(t[3])));
	return n.getUTCFullYear() === Number(t[1]) && n.getUTCMonth() === Number(t[2]) - 1 && n.getUTCDate() === Number(t[3]);
}
function In(e, t) {
	if (t === "UPLOADED") return B(e, "needsFix.document.uploaded");
	if (t === "DRAFT") return B(e, "needsFix.document.draft");
}
function Ln({ locale: e, rowNumber: t, fieldKey: n, state: r, idTypes: i, issue: a, hint: o, onChange: s }) {
	let c = r.values[n] ?? "", l = r.original[n] ?? "", u = c !== l, d = `uam-needs-fix-${String(t)}-${n}`, f = Pn(n, i), p = f !== null && c !== "" && !f.some((e) => e.value === c) ? [...f, {
		value: c,
		label: B(e, "needsFix.option.invalid", { value: c })
	}] : f, m = `${d}-issue`, h = `${d}-hint`, g = [...a === void 0 ? [] : [m], ...o === void 0 ? [] : [h]].join(" "), _ = {
		id: d,
		"data-field-key": n,
		"data-edited": u ? "true" : void 0,
		"aria-invalid": a !== void 0 || void 0,
		"aria-describedby": g === "" ? void 0 : g,
		value: c,
		onChange: (e) => {
			s(e.target.value);
		}
	};
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "uam-fix-field",
		children: [
			/* @__PURE__ */ (0, H.jsx)("label", {
				htmlFor: d,
				children: B(e, `needsFix.field.${n}`)
			}),
			f === null ? /* @__PURE__ */ (0, H.jsx)("input", {
				..._,
				type: An.has(n) && (c === "" || Fn(c)) ? "date" : "text",
				placeholder: B(e, "needsFix.field.notProvided"),
				...jn.has(n) ? {
					maxLength: 2,
					className: "uam-country-code"
				} : {}
			}) : /* @__PURE__ */ (0, H.jsxs)("select", {
				..._,
				"data-placeholder": c === "" ? "true" : void 0,
				children: [/* @__PURE__ */ (0, H.jsx)("option", {
					value: "",
					children: B(e, "needsFix.field.notProvided")
				}), p?.map((t) => /* @__PURE__ */ (0, H.jsx)("option", {
					value: t.value,
					children: t.label ?? B(e, t.labelKey ?? "")
				}, t.value))]
			}),
			o === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("span", {
				className: "uam-field-hint",
				id: h,
				"data-document-number-hint": !0,
				children: o
			}),
			a === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("span", {
				className: "uam-field-issue",
				id: m,
				children: B(e, `needsFix.issue.${a.code}`)
			}),
			u ? /* @__PURE__ */ (0, H.jsx)("span", {
				className: "uam-edit-trace",
				children: l === "" ? B(e, "needsFix.edited.wasEmpty") : /* @__PURE__ */ (0, H.jsxs)(H.Fragment, { children: [
					B(e, "needsFix.edited"),
					" · ",
					B(e, "needsFix.edited.was", { value: l })
				] })
			}) : null
		]
	});
}
function Rn(e) {
	return e.savedValues !== null && e.editor.fieldIssues.length === 0;
}
function zn(e) {
	return e.savedValues !== null && e.editor.fieldIssues.length > 0;
}
function Bn({ locale: e, conflict: t, state: n, dispatch: r }) {
	let i = (0, c.useRef)({}), a = t.candidates.filter((e) => n.decisions[e.candidateId] === "REMOVE");
	function o(e, a) {
		let o = n.preferred[t.conflictId] === e;
		if (r({
			kind: "SET_DECISION",
			conflictId: t.conflictId,
			candidateId: e,
			action: a
		}), a === "REMOVE" && o) {
			let r = t.candidates.find((t) => t.candidateId !== e && n.decisions[t.candidateId] === "KEEP");
			r !== void 0 && queueMicrotask(() => {
				i.current[r.candidateId]?.focus();
			});
		}
	}
	function s(e, t, n) {
		let r = e.key === "ArrowLeft" ? "KEEP" : e.key === "ArrowRight" ? "REMOVE" : null;
		r !== null && r !== n && (e.preventDefault(), o(t, r), e.currentTarget.parentElement?.querySelector(`[data-decision="${r}"]`)?.focus());
	}
	return /* @__PURE__ */ (0, H.jsxs)("section", {
		className: "uam-conflict",
		"data-conflict-id": t.conflictId,
		children: [
			/* @__PURE__ */ (0, H.jsx)("h4", { children: t.reason }),
			/* @__PURE__ */ (0, H.jsx)("p", { children: B(e, "needsFix.conflict.hint") }),
			/* @__PURE__ */ (0, H.jsx)("div", {
				className: "uam-conflict-candidates",
				children: t.candidates.map((a) => {
					let c = n.decisions[a.candidateId], l = a.origin === "UPLOAD" ? n.values[Mn[t.family]] ?? "" : a.summary;
					return /* @__PURE__ */ (0, H.jsxs)("div", {
						className: "uam-candidate",
						"data-removed": c === "REMOVE" ? "true" : void 0,
						"data-candidate-id": a.candidateId,
						"data-candidate-origin": a.origin,
						children: [
							/* @__PURE__ */ (0, H.jsxs)("div", {
								className: "uam-candidate-copy",
								children: [c === "REMOVE" ? /* @__PURE__ */ (0, H.jsx)("del", { children: l }) : /* @__PURE__ */ (0, H.jsx)("strong", { children: l }), /* @__PURE__ */ (0, H.jsx)("span", { children: a.origin === "UPLOAD" ? B(e, "needsFix.conflict.fromUpload") : B(e, "needsFix.conflict.onRecord", { detail: a.detail[Nn[t.family]] ?? Object.values(a.detail)[0] ?? "" }) })]
							}),
							/* @__PURE__ */ (0, H.jsxs)("label", {
								className: "uam-preferred-choice",
								children: [/* @__PURE__ */ (0, H.jsx)("input", {
									type: "radio",
									name: `preferred-${t.conflictId}`,
									checked: n.preferred[t.conflictId] === a.candidateId,
									disabled: c === "REMOVE",
									onChange: () => {
										r({
											kind: "SET_PREFERRED",
											conflictId: t.conflictId,
											candidateId: a.candidateId
										});
									}
								}), n.preferred[t.conflictId] === a.candidateId ? /* @__PURE__ */ (0, H.jsx)(un, {
									tone: "new",
									label: B(e, "needsFix.conflict.preferred")
								}) : B(e, "needsFix.conflict.preferred")]
							}),
							/* @__PURE__ */ (0, H.jsx)("div", {
								className: "uam-decision",
								role: "radiogroup",
								"aria-label": a.summary,
								children: ["KEEP", "REMOVE"].map((t) => /* @__PURE__ */ (0, H.jsx)("button", {
									type: "button",
									role: "radio",
									"aria-checked": c === t,
									"data-candidate-id": a.candidateId,
									"data-decision": t,
									ref: t === "KEEP" ? (e) => {
										i.current[a.candidateId] = e;
									} : void 0,
									onClick: () => {
										o(a.candidateId, t);
									},
									onKeyDown: (e) => {
										s(e, a.candidateId, t);
									},
									children: B(e, t === "KEEP" ? "needsFix.conflict.keep" : "needsFix.conflict.remove")
								}, t))
							})
						]
					}, a.candidateId);
				})
			}),
			a.length === 0 ? null : /* @__PURE__ */ (0, H.jsx)("p", {
				className: "uam-removal-count",
				children: B(e, "needsFix.conflict.removalCount", { n: String(a.length) })
			})
		]
	});
}
function Vn({ locale: e, model: t }) {
	let [n, r] = (0, c.useState)(null), [i, a] = (0, c.useReducer)((e, t) => Tn(e, t), null), [o, s] = (0, c.useState)(""), [l, u] = (0, c.useState)(!1), [d, f] = (0, c.useState)(!1), [p, m] = (0, c.useState)(null), h = (0, c.useRef)(null), g = (0, c.useRef)(!1), _ = (0, c.useRef)(null), v = (0, c.useRef)(null), y = (0, c.useRef)(!1), b = (0, c.useRef)(null), x = (0, c.useRef)(null), S = t.records?.items ?? [], C = S.find((e) => e.rowNumber === n) ?? S[0];
	(0, c.useEffect)(() => {
		t.records !== null && r((e) => t.records?.items.some((t) => t.rowNumber === e) === !0 ? e : t.records?.items[0]?.rowNumber ?? null);
	}, [t.records]), (0, c.useEffect)(() => {
		C !== void 0 && a({
			kind: "LOAD",
			record: C
		});
	}, [C]), (0, c.useEffect)(() => {
		p === C?.rowNumber && v.current?.focus();
	}, [p, C?.rowNumber]), (0, c.useEffect)(() => {
		p !== null && p !== C?.rowNumber && (y.current = !1, m(null));
	}, [p, C?.rowNumber]), (0, c.useEffect)(() => {
		!d && g.current && (g.current = !1, h.current?.isConnected === !0 && h.current.focus());
	}, [d]), (0, c.useEffect)(() => {
		p === null && y.current && (y.current = !1, _.current?.focus());
	}, [p]), (0, c.useEffect)(() => {
		let e = x.current;
		if (e === null || t.records === null || t.records.page === e.fromPage || i === null || i.rowNumber !== C?.rowNumber) return;
		x.current = null;
		let n = b.current?.querySelector(".uam-pagination");
		(n?.querySelector(`[data-action="${e.action}"]:not(:disabled)`) ?? n?.querySelector("button:not(:disabled)"))?.focus();
	}, [
		t.records,
		C?.rowNumber,
		i
	]);
	async function w() {
		await t.onRefreshPreview() && f(!0);
	}
	async function T(e) {
		let n = await t.onSubmitCorrections(e);
		n !== null && (f(!1), t.onOpenJob(n));
	}
	function E(e) {
		f(!1), t.onOpenJob(e);
	}
	function D() {
		g.current = !0, f(!1);
	}
	function O() {
		return /* @__PURE__ */ (0, H.jsxs)("div", {
			className: "uam-fix-submit",
			children: [
				/* @__PURE__ */ (0, H.jsxs)("div", {
					className: "uam-fix-submit-copy",
					children: [/* @__PURE__ */ (0, H.jsx)("h3", { children: B(e, "corrections.toolbar.title") }), /* @__PURE__ */ (0, H.jsx)("p", { children: B(e, "corrections.toolbar.description") })]
				}),
				/* @__PURE__ */ (0, H.jsx)("button", {
					type: "button",
					className: "uam-primary",
					"data-action": "open-corrections",
					disabled: t.preview === null || t.previewRefreshing || t.submitBusy,
					onClick: (e) => {
						h.current = e.currentTarget, w();
					},
					children: B(e, "corrections.submit.open", { count: V(t.preview?.items.length ?? 0) })
				}),
				!d && t.submitError !== null ? /* @__PURE__ */ (0, H.jsx)(on, { message: t.submitError }) : null,
				d && t.preview !== null ? /* @__PURE__ */ (0, H.jsx)(wn, {
					locale: e,
					preview: t.preview,
					busy: t.submitBusy,
					refreshing: t.previewRefreshing,
					errorMessage: t.submitError,
					duplicateJobId: t.duplicateJobId,
					onSubmit: (e) => {
						T(e);
					},
					onClose: D,
					onOpenDuplicateJob: E
				}) : null
			]
		});
	}
	if (t.error !== null) return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "uam-needs-fix",
		children: [O(), /* @__PURE__ */ (0, H.jsx)(on, { message: t.error })]
	});
	if (t.records === null) return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "uam-needs-fix",
		children: [O(), /* @__PURE__ */ (0, H.jsx)(rn, { label: B(e, "needsFix.loading") })]
	});
	if (S.length === 0 || C === void 0) return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "uam-needs-fix",
		children: [O(), /* @__PURE__ */ (0, H.jsx)(an, { message: B(e, "needsFix.empty") })]
	});
	if (i === null || i.rowNumber !== C.rowNumber) return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "uam-needs-fix",
		children: [O(), /* @__PURE__ */ (0, H.jsx)(rn, { label: B(e, "needsFix.loading") })]
	});
	let k = C, A = k.editor, ee = i, j = t.records, te = S.findIndex((e) => e.rowNumber === k.rowNumber);
	function M() {
		let e = S.slice(te + 1).find((e) => !Rn(e)) ?? S.find((e, t) => t !== te && !Rn(e));
		e !== void 0 && r(e.rowNumber);
	}
	function N(e) {
		y.current = !1, m(null), a({
			kind: "LOAD",
			record: e
		}), r(e.rowNumber);
	}
	function ne(e) {
		x.current = {
			action: e < j.page ? "previous" : "next",
			fromPage: j.page
		}, t.onPage(e);
	}
	function re(e) {
		y.current = e, m(null);
	}
	async function ie() {
		u(!0);
		try {
			await t.onSave(k.rowNumber, En(ee, k.conflicts)), s(B(e, "needsFix.saved", { row: String(k.rowNumber) }));
		} finally {
			u(!1);
		}
	}
	async function P() {
		u(!0);
		try {
			await t.onDelete(k.rowNumber), m(null), M();
		} finally {
			u(!1);
		}
	}
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "uam-needs-fix",
		children: [
			/* @__PURE__ */ (0, H.jsx)(cn, { message: o }),
			O(),
			/* @__PURE__ */ (0, H.jsxs)("aside", {
				className: "uam-fix-queue",
				ref: b,
				children: [
					/* @__PURE__ */ (0, H.jsxs)("div", {
						className: "uam-fix-queue-header",
						children: [/* @__PURE__ */ (0, H.jsx)("h3", { children: B(e, "needsFix.queue.heading") }), /* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "needsFix.queue.count", { count: V(j.total) }) })]
					}),
					/* @__PURE__ */ (0, H.jsx)("div", {
						className: "uam-fix-queue-scroll",
						children: S.map((t) => /* @__PURE__ */ (0, H.jsxs)("button", {
							type: "button",
							"data-queue-row": t.rowNumber,
							"data-resolved": Rn(t) ? "true" : void 0,
							"data-saved-with-issues": zn(t) ? "true" : void 0,
							"aria-current": t.rowNumber === C.rowNumber ? "true" : void 0,
							onClick: () => {
								N(t);
							},
							children: [
								/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "needsFix.queue.row", { row: String(t.rowNumber) }) }),
								/* @__PURE__ */ (0, H.jsx)(un, {
									tone: fn[t.state],
									label: B(e, `state.${t.state}`)
								}),
								/* @__PURE__ */ (0, H.jsx)("strong", { children: t.displayName }),
								t.reasonSummary === "" ? null : /* @__PURE__ */ (0, H.jsx)("small", {
									className: "uam-fix-reason",
									title: t.reasonSummary,
									children: t.reasonSummary
								}),
								Rn(t) ? /* @__PURE__ */ (0, H.jsx)("small", { children: B(e, "needsFix.queue.resolved") }) : zn(t) ? /* @__PURE__ */ (0, H.jsx)("small", { children: B(e, "needsFix.queue.savedWithIssues") }) : null
							]
						}, t.rowNumber))
					}),
					/* @__PURE__ */ (0, H.jsx)(ln, {
						page: j.page,
						pageSize: j.pageSize,
						total: j.total,
						locale: e,
						onPage: ne
					})
				]
			}),
			/* @__PURE__ */ (0, H.jsxs)("div", {
				className: "uam-fix-editor",
				children: [
					/* @__PURE__ */ (0, H.jsxs)("section", {
						className: "uam-cmp-note",
						children: [/* @__PURE__ */ (0, H.jsx)("h3", { children: B(e, "needsFix.cmp.source") }), /* @__PURE__ */ (0, H.jsx)("p", { children: C.reasonDetail })]
					}),
					A.kind === "NOT_CORRECTABLE" ? /* @__PURE__ */ (0, H.jsx)("section", {
						className: "uam-editor-unavailable",
						children: /* @__PURE__ */ (0, H.jsx)("p", { children: B(e, "needsFix.editor.notCorrectable") })
					}) : /* @__PURE__ */ (0, H.jsxs)(H.Fragment, { children: [A.kind === "NOT_KEPT" ? /* @__PURE__ */ (0, H.jsx)("p", {
						className: "uam-editor-note",
						children: B(e, "needsFix.editor.notKept")
					}) : null, kn.map((n) => /* @__PURE__ */ (0, H.jsxs)("fieldset", { children: [
						/* @__PURE__ */ (0, H.jsx)("legend", { children: B(e, n.labelKey) }),
						C.conflicts.filter((e) => e.family === n.family).map((t) => /* @__PURE__ */ (0, H.jsx)(Bn, {
							locale: e,
							conflict: t,
							state: ee,
							dispatch: a
						}, t.conflictId)),
						/* @__PURE__ */ (0, H.jsx)("div", {
							className: "uam-fix-grid",
							children: n.fields.map((n) => {
								let r = A.fieldIssues.find((e) => e.field === n), i = n === "documentNumber" ? In(e, A.documentNumber) : void 0;
								return /* @__PURE__ */ (0, H.jsx)(Ln, {
									locale: e,
									rowNumber: k.rowNumber,
									fieldKey: n,
									state: ee,
									idTypes: t.idTypes,
									...r === void 0 ? {} : { issue: r },
									...i === void 0 ? {} : { hint: i },
									onChange: (e) => {
										a({
											kind: "SET_FIELD",
											key: n,
											value: e
										});
									}
								}, n);
							})
						})
					] }, n.family))] }),
					/* @__PURE__ */ (0, H.jsxs)("footer", {
						className: "uam-fix-actions",
						children: [/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "needsFix.position", {
							row: String(k.rowNumber),
							index: String((j.page - 1) * j.pageSize + te + 1),
							total: String(j.total)
						}) }), p === k.rowNumber ? /* @__PURE__ */ (0, H.jsxs)("div", {
							className: "uam-delete-confirm",
							role: "alertdialog",
							"aria-labelledby": `uam-delete-title-${String(k.rowNumber)}`,
							"aria-describedby": `uam-delete-description-${String(k.rowNumber)}`,
							onKeyDown: (e) => {
								e.key === "Escape" && (e.preventDefault(), re(!0));
							},
							children: [/* @__PURE__ */ (0, H.jsxs)("div", {
								className: "uam-delete-confirm-copy",
								children: [/* @__PURE__ */ (0, H.jsx)("strong", {
									id: `uam-delete-title-${String(k.rowNumber)}`,
									children: B(e, "needsFix.deleteConfirm.title", { row: String(k.rowNumber) })
								}), /* @__PURE__ */ (0, H.jsxs)("div", {
									id: `uam-delete-description-${String(k.rowNumber)}`,
									children: [
										/* @__PURE__ */ (0, H.jsx)("p", { children: B(e, "needsFix.deleteConfirm.body") }),
										k.savedValues === null ? null : /* @__PURE__ */ (0, H.jsx)("p", { children: B(e, "needsFix.deleteConfirm.draft") }),
										/* @__PURE__ */ (0, H.jsx)("p", { children: B(e, "needsFix.deleteConfirm.restore") })
									]
								})]
							}), /* @__PURE__ */ (0, H.jsxs)("div", {
								className: "uam-delete-confirm-actions",
								children: [/* @__PURE__ */ (0, H.jsx)("button", {
									ref: v,
									type: "button",
									"data-action": "delete-cancel",
									disabled: l,
									onClick: () => {
										re(!0);
									},
									children: B(e, "needsFix.deleteConfirm.cancel")
								}), /* @__PURE__ */ (0, H.jsx)("button", {
									type: "button",
									className: "uam-delete-danger",
									"data-action": "delete-confirm",
									disabled: l,
									onClick: () => {
										P();
									},
									children: l ? B(e, "needsFix.deleteConfirm.deleting") : B(e, "needsFix.deleteConfirm.confirm")
								})]
							})]
						}) : /* @__PURE__ */ (0, H.jsxs)("div", { children: [/* @__PURE__ */ (0, H.jsx)("button", {
							ref: _,
							type: "button",
							className: "uam-quiet",
							"data-action": "delete",
							disabled: l,
							onClick: () => {
								m(k.rowNumber);
							},
							children: B(e, "needsFix.delete")
						}), A.kind === "NOT_CORRECTABLE" ? null : /* @__PURE__ */ (0, H.jsx)("button", {
							type: "button",
							"data-action": "save",
							disabled: l,
							onClick: () => {
								ie();
							},
							children: B(e, "needsFix.action.save")
						})] })]
					})
				]
			})
		]
	});
}
//#endregion
//#region src/views/DeletedRecordsPanel.tsx
function Hn(e, t) {
	let n = new Date(t);
	return Number.isNaN(n.getTime()) ? t : new Intl.DateTimeFormat(e, {
		day: "numeric",
		month: "short",
		year: "numeric",
		hour: "2-digit",
		minute: "2-digit"
	}).format(n);
}
function Un({ locale: e = "en-SG", records: t, onRestore: n }) {
	let [r, i] = (0, c.useState)(/* @__PURE__ */ new Set()), [a, o] = (0, c.useState)("");
	async function s(t) {
		i((e) => /* @__PURE__ */ new Set([...e, t]));
		try {
			await n(t), o(B(e, "deleted.restored", { row: String(t) }));
		} catch {
			o("");
		} finally {
			i((e) => {
				let n = new Set(e);
				return n.delete(t), n;
			});
		}
	}
	let l = t.length === 0 ? /* @__PURE__ */ (0, H.jsxs)(H.Fragment, { children: [/* @__PURE__ */ (0, H.jsx)("h3", { children: B(e, "deleted.emptyTitle") }), /* @__PURE__ */ (0, H.jsx)(an, { message: B(e, "deleted.emptyBody") })] }) : /* @__PURE__ */ (0, H.jsx)(sn, {
		caption: B(e, "deleted.caption"),
		columns: [
			{
				key: "row",
				label: B(e, "results.column.row")
			},
			{
				key: "name",
				label: B(e, "results.column.name")
			},
			{
				key: "was",
				label: B(e, "deleted.column.was")
			},
			{
				key: "deleted",
				label: B(e, "deleted.column.deleted")
			},
			{
				key: "action",
				label: B(e, "deleted.column.action"),
				visuallyHidden: !0
			}
		],
		rows: t.map((t) => ({
			id: `deleted-${String(t.rowNumber)}`,
			cells: [
				String(t.rowNumber),
				/* @__PURE__ */ (0, H.jsxs)("div", {
					className: "uam-deleted-name",
					children: [/* @__PURE__ */ (0, H.jsx)("strong", { children: t.displayName === "" ? B(e, "results.row.unnamed", { row: String(t.rowNumber) }) : t.displayName }), t.reasonDetail === "" ? null : /* @__PURE__ */ (0, H.jsx)("small", { children: t.reasonDetail })]
				}),
				/* @__PURE__ */ (0, H.jsx)(un, {
					tone: fn[t.stateBefore],
					label: B(e, `state.${t.stateBefore}`)
				}),
				/* @__PURE__ */ (0, H.jsxs)("div", {
					className: "uam-deleted-when",
					children: [/* @__PURE__ */ (0, H.jsx)("time", {
						dateTime: t.deletedAt,
						children: Hn(e, t.deletedAt)
					}), /* @__PURE__ */ (0, H.jsx)("small", { children: B(e, "deleted.deletedBy", { operator: t.deletedBy }) })]
				}),
				/* @__PURE__ */ (0, H.jsx)("button", {
					type: "button",
					"data-restore-row": t.rowNumber,
					disabled: r.has(t.rowNumber),
					onClick: () => {
						s(t.rowNumber);
					},
					children: r.has(t.rowNumber) ? B(e, "deleted.restoring") : B(e, "deleted.restore")
				})
			]
		}))
	});
	return /* @__PURE__ */ (0, H.jsxs)("section", {
		className: "uam-deleted-records",
		"aria-label": B(e, "results.tab.deleted"),
		children: [/* @__PURE__ */ (0, H.jsx)(cn, { message: a }), l]
	});
}
//#endregion
//#region src/views/ResultsView.tsx
var Wn = [
	"ALL",
	"SUCCEEDED",
	"ATTENTION",
	"FAILED",
	"PENDING",
	"DELETED"
], Gn = {
	ALL: "results.tab.all",
	SUCCEEDED: "results.tab.succeeded",
	FAILED: "results.tab.failed",
	PENDING: "results.tab.pending",
	SKIPPED: "results.tab.all",
	SENT: "results.tab.pending",
	RESOLVED: "results.tab.succeeded",
	NEEDS_FIX: "needsFix.tab",
	AWAITING_REVIEW: "state.AWAITING_REVIEW",
	INVESTIGATE: "state.INVESTIGATE",
	DISMISSED: "state.DISMISSED",
	ATTENTION: "results.tab.attention",
	DELETED: "results.tab.deleted"
}, Kn = {
	PENDING: "wait",
	SUCCEEDED: "ok",
	FAILED: "bad",
	SKIPPED: "neutral"
}, qn = [
	"total",
	"pending",
	"succeeded",
	"failed",
	"skipped"
], Jn = [
	"dob",
	"name",
	"mobile",
	"email"
];
function Yn(e) {
	return e.delivery?.uploadState === "FAILED" && e.counts.pending !== null && e.counts.pending > 0 ? {
		delivery: e.delivery,
		pending: e.counts.pending
	} : null;
}
function Xn(e, t) {
	let n = V(t.counts.total);
	switch (t.status) {
		case "RECEIVED":
		case "VALIDATING": return B(e, "results.validating", { total: n });
		case "READY":
		case "PROCESSING":
			{
				let n = Yn(t);
				if (n !== null) return B(e, "results.deliveryFailure.unresolved", { pending: V(n.pending) });
			}
			return t.counts.pending === null ? "" : B(e, "results.processing", {
				done: V(t.counts.total - t.counts.pending),
				total: n
			});
		case "COMPLETED": return t.counts.succeeded === null ? "" : B(e, "results.completed", {
			succeeded: V(t.counts.succeeded),
			total: n
		});
		case "COMPLETED_WITH_ERRORS": return t.counts.succeeded === null ? "" : B(e, "results.completedWithErrors", {
			succeeded: V(t.counts.succeeded),
			total: n
		});
		case "VALIDATION_FAILED": return B(e, "results.validationFailed");
		case "CANCELLED": return B(e, "results.cancelled");
		default: return B(e, "results.failed");
	}
}
function Zn({ locale: e, job: t }) {
	let n = Yn(t);
	if (n === null) return null;
	let r = [
		"READY",
		"CLAIMED",
		"RETRY_WAIT",
		"WAITING"
	].includes(n.delivery.deliveryState);
	return /* @__PURE__ */ (0, H.jsxs)("section", {
		className: "uam-delivery-failure",
		role: "alert",
		"aria-labelledby": "uam-delivery-failure-heading",
		children: [
			/* @__PURE__ */ (0, H.jsx)("h3", {
				id: "uam-delivery-failure-heading",
				children: B(e, "results.deliveryFailure.heading")
			}),
			/* @__PURE__ */ (0, H.jsx)("p", { children: B(e, "results.deliveryFailure.incomplete") }),
			/* @__PURE__ */ (0, H.jsx)("p", { children: B(e, "results.deliveryFailure.unresolved", { pending: V(n.pending) }) }),
			/* @__PURE__ */ (0, H.jsx)("p", { children: B(e, r ? "results.deliveryFailure.checking" : "results.deliveryFailure.stopped") })
		]
	});
}
function Qn(e) {
	return e.counts.pending === null && e.counts.succeeded === null && e.counts.failed === null && e.counts.skipped === null;
}
function $n(e, t, n) {
	if (t === "ALL") return Qn(e) ? "" : ` ${V(e.counts.total)}`;
	if (t === "ATTENTION") {
		let t = [
			e.counts.delivery.needsFix,
			e.counts.delivery.awaitingReview,
			e.counts.delivery.investigate
		];
		return t.some((e) => e === null) ? "" : ` ${V(t.reduce((e, t) => e + (t ?? 0), 0))}`;
	}
	if (t === "DELETED") return ` ${V(n)}`;
	if (t === "NEEDS_FIX" || t === "SENT" || t === "RESOLVED" || t === "AWAITING_REVIEW" || t === "INVESTIGATE" || t === "DISMISSED") return "";
	let r = t === "SUCCEEDED" ? e.counts.succeeded : t === "FAILED" ? e.counts.failed : t === "PENDING" ? e.counts.pending : e.counts.skipped;
	return r === null ? "" : ` ${V(r)}`;
}
function er(e, t) {
	return t === null ? B(e, "results.count.unknown") : V(t);
}
function tr({ locale: e, job: t, band: n, onOpenJob: r }) {
	let i = t.correctedFromJobId;
	return /* @__PURE__ */ (0, H.jsxs)("header", {
		className: "uam-results-header",
		children: [
			/* @__PURE__ */ (0, H.jsxs)("div", {
				className: "uam-band",
				children: [/* @__PURE__ */ (0, H.jsxs)("div", {
					className: "uam-band-copy",
					children: [/* @__PURE__ */ (0, H.jsx)("h2", {
						className: "uam-fname",
						children: t.fileName
					}), /* @__PURE__ */ (0, H.jsx)("span", {
						className: "uam-prog",
						children: n
					})]
				}), i === null ? null : /* @__PURE__ */ (0, H.jsx)("button", {
					type: "button",
					className: "uam-secondary-action",
					"data-action": "open-source-job",
					onClick: () => {
						r(i);
					},
					children: B(e, "results.lineage.source")
				})]
			}),
			/* @__PURE__ */ (0, H.jsxs)("dl", {
				className: "uam-job-meta",
				children: [
					/* @__PURE__ */ (0, H.jsxs)("div", { children: [/* @__PURE__ */ (0, H.jsx)("dt", { children: B(e, "results.header.status") }), /* @__PURE__ */ (0, H.jsx)("dd", { children: /* @__PURE__ */ (0, H.jsx)(un, {
						tone: Yn(t) === null ? dn[t.status] : "bad",
						label: Yn(t) === null ? B(e, `jobStatus.${t.status}`) : B(e, "results.deliveryFailure.heading")
					}) })] }),
					/* @__PURE__ */ (0, H.jsxs)("div", { children: [/* @__PURE__ */ (0, H.jsx)("dt", { children: B(e, "results.header.submittedBy") }), /* @__PURE__ */ (0, H.jsx)("dd", { children: t.submittedBy })] }),
					/* @__PURE__ */ (0, H.jsxs)("div", { children: [/* @__PURE__ */ (0, H.jsx)("dt", { children: B(e, "results.header.submittedAt") }), /* @__PURE__ */ (0, H.jsx)("dd", { children: /* @__PURE__ */ (0, H.jsx)("time", {
						dateTime: t.submittedAt,
						children: t.submittedAt
					}) })] }),
					/* @__PURE__ */ (0, H.jsxs)("div", {
						className: "uam-job-reason",
						children: [/* @__PURE__ */ (0, H.jsx)("dt", { children: B(e, "results.header.reason") }), /* @__PURE__ */ (0, H.jsx)("dd", { children: t.reason })]
					})
				]
			}),
			/* @__PURE__ */ (0, H.jsx)("dl", {
				className: "uam-job-counts",
				children: qn.map((n) => /* @__PURE__ */ (0, H.jsxs)("div", { children: [/* @__PURE__ */ (0, H.jsx)("dt", { children: B(e, `results.count.${n}`) }), /* @__PURE__ */ (0, H.jsx)("dd", { children: er(e, t.counts[n]) })] }, n))
			})
		]
	});
}
function nr({ locale: e, record: t }) {
	let n = Jn.flatMap((e) => {
		let n = t.submittedValues[e];
		return n === void 0 ? [] : [{
			field: e,
			value: n
		}];
	});
	return n.length === 0 ? /* @__PURE__ */ (0, H.jsx)("span", {
		className: "uam-muted",
		children: B(e, "results.value.none")
	}) : /* @__PURE__ */ (0, H.jsx)("dl", {
		className: "uam-submitted-values",
		children: n.map(({ field: t, value: n }) => /* @__PURE__ */ (0, H.jsxs)("div", { children: [/* @__PURE__ */ (0, H.jsx)("dt", { children: B(e, `results.field.${t}`) }), /* @__PURE__ */ (0, H.jsx)("dd", { children: n })] }, t))
	});
}
function rr({ locale: e, record: t, onOpenJob: n }) {
	let r = t.supersededByJobId, i = t.errorMessage === null ? null : t.errorCode === null ? t.errorMessage : Yt(e, {
		code: t.errorCode,
		message: t.errorMessage
	}), a = t.outcome === "CREATED" ? /* @__PURE__ */ (0, H.jsx)(un, {
		tone: "new",
		label: B(e, "outcome.CREATED")
	}) : t.outcome === "UPDATED" ? /* @__PURE__ */ (0, H.jsx)(un, {
		tone: "neutral",
		label: B(e, "outcome.UPDATED")
	}) : /* @__PURE__ */ (0, H.jsx)(un, {
		tone: "neutral",
		label: B(e, "results.count.unknown")
	});
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "uam-detail",
		children: [
			/* @__PURE__ */ (0, H.jsxs)("section", { children: [
				/* @__PURE__ */ (0, H.jsx)("h3", { children: B(e, "results.detail.outcome") }),
				/* @__PURE__ */ (0, H.jsxs)("div", {
					className: "uam-detail-badges",
					children: [
						/* @__PURE__ */ (0, H.jsx)(un, {
							tone: Kn[t.status],
							label: B(e, `status.${t.status}`)
						}),
						/* @__PURE__ */ (0, H.jsx)(un, {
							tone: fn[t.recordState],
							label: B(e, `state.${t.recordState}`)
						}),
						a
					]
				}),
				t.status !== "FAILED" || t.errorCode === null && i === null ? null : /* @__PURE__ */ (0, H.jsxs)("p", {
					className: "uam-detail-error",
					children: [t.errorCode === null ? null : /* @__PURE__ */ (0, H.jsx)("strong", { children: t.errorCode }), i === null ? null : /* @__PURE__ */ (0, H.jsx)("span", { children: i })]
				}),
				r === null ? null : /* @__PURE__ */ (0, H.jsxs)("div", {
					className: "uam-detail-lineage",
					children: [/* @__PURE__ */ (0, H.jsxs)("div", {
						className: "uam-detail-lineage-copy",
						children: [/* @__PURE__ */ (0, H.jsx)("strong", { children: B(e, "results.lineage.replacementTitle") }), /* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "results.lineage.replacementDescription") })]
					}), /* @__PURE__ */ (0, H.jsx)("button", {
						type: "button",
						className: "uam-secondary-action",
						"data-action": "open-replacement-job",
						onClick: () => {
							n(r);
						},
						children: B(e, "results.lineage.replacement")
					})]
				})
			] }),
			/* @__PURE__ */ (0, H.jsxs)("section", { children: [/* @__PURE__ */ (0, H.jsx)("h3", { children: B(e, "results.column.document") }), /* @__PURE__ */ (0, H.jsxs)("dl", {
				className: "uam-detail-list",
				children: [
					/* @__PURE__ */ (0, H.jsxs)("div", { children: [/* @__PURE__ */ (0, H.jsx)("dt", { children: B(e, "needsFix.field.documentType") }), /* @__PURE__ */ (0, H.jsx)("dd", { children: t.idType })] }),
					/* @__PURE__ */ (0, H.jsxs)("div", { children: [/* @__PURE__ */ (0, H.jsx)("dt", { children: B(e, "needsFix.field.issuingCountry") }), /* @__PURE__ */ (0, H.jsx)("dd", { children: t.issuingCountry })] }),
					/* @__PURE__ */ (0, H.jsxs)("div", { children: [/* @__PURE__ */ (0, H.jsx)("dt", { children: B(e, "results.document.number") }), /* @__PURE__ */ (0, H.jsx)("dd", {
						"data-field": "document-number",
						children: B(e, "results.document.numberWithheld")
					})] }),
					/* @__PURE__ */ (0, H.jsxs)("div", { children: [/* @__PURE__ */ (0, H.jsx)("dt", { children: B(e, "results.document.uuid") }), /* @__PURE__ */ (0, H.jsx)("dd", { children: t.uuid ?? B(e, "results.document.uuidUnmatched") })] })
				]
			})] }),
			/* @__PURE__ */ (0, H.jsxs)("section", { children: [/* @__PURE__ */ (0, H.jsx)("h3", { children: B(e, "results.column.submittedValues") }), /* @__PURE__ */ (0, H.jsx)(nr, {
				locale: e,
				record: t
			})] })
		]
	});
}
function ir(e, t, n, r, i) {
	let a = t.status === "FAILED", o = `uam-record-${String(t.rowNumber)}-detail`, s = a && t.errorCode !== null && t.errorMessage !== null ? Yt(e, {
		code: t.errorCode,
		message: t.errorMessage
	}) : a && t.errorMessage !== null ? t.errorMessage : null;
	return {
		id: o,
		...a ? { tone: "bad" } : {},
		cells: [
			t.rowNumber,
			/* @__PURE__ */ (0, H.jsxs)("button", {
				type: "button",
				className: "uam-namebtn",
				"aria-expanded": n,
				"aria-controls": o,
				"aria-label": `${B(e, n ? "results.detail.hide" : "results.detail.show")}: ${t.displayName ?? B(e, "results.row.unnamed", { row: String(t.rowNumber) })}`,
				"data-fallback": t.displayName === null ? "true" : void 0,
				onClick: r,
				children: [t.displayName ?? B(e, "results.row.unnamed", { row: String(t.rowNumber) }), /* @__PURE__ */ (0, H.jsx)("small", { children: `${t.idType} · ${t.issuingCountry}` })]
			}, "name"),
			/* @__PURE__ */ (0, H.jsx)(un, {
				tone: Kn[t.status],
				label: B(e, `status.${t.status}`)
			}, "status"),
			/* @__PURE__ */ (0, H.jsx)(un, {
				tone: fn[t.recordState],
				label: B(e, `state.${t.recordState}`)
			}, "state"),
			t.outcome === "CREATED" ? /* @__PURE__ */ (0, H.jsx)(un, {
				tone: "new",
				label: B(e, "outcome.CREATED")
			}, "outcome") : t.outcome === "UPDATED" ? /* @__PURE__ */ (0, H.jsx)("span", {
				className: "uam-updated",
				children: B(e, "outcome.UPDATED")
			}, "outcome") : null
		],
		...s === null ? {} : { expansion: s },
		...n ? { detail: /* @__PURE__ */ (0, H.jsx)(rr, {
			locale: e,
			record: t,
			onOpenJob: i
		}) } : {}
	};
}
function ar({ locale: e, job: t, records: n, filter: r, onFilter: i, onPage: a, onDownloadReport: o, onUploadAnother: s, onBackToJobs: l, onOpenJob: u = () => void 0, needsFix: d, deletedRecords: f = [], onRestoreDeleted: p = () => Promise.resolve() }) {
	let [m, h] = (0, c.useState)(null), g = /* @__PURE__ */ (0, H.jsx)("button", {
		type: "button",
		className: "uam-back",
		onClick: l,
		children: B(e, "results.backToJobs")
	});
	if (t === null) return /* @__PURE__ */ (0, H.jsxs)("section", {
		className: "uam-results",
		children: [g, /* @__PURE__ */ (0, H.jsx)(rn, { label: B(e, "results.loading") })]
	});
	let _ = Xn(e, t), v = t.counts.failed !== null && t.counts.failed > 0, y = [
		{
			key: "row",
			label: B(e, "results.column.row")
		},
		{
			key: "name",
			label: B(e, "results.column.name")
		},
		{
			key: "status",
			label: B(e, "results.column.status")
		},
		{
			key: "state",
			label: B(e, "results.column.state")
		},
		{
			key: "result",
			label: B(e, "results.column.result")
		}
	];
	return /* @__PURE__ */ (0, H.jsxs)("section", {
		className: "uam-results",
		children: [
			g,
			/* @__PURE__ */ (0, H.jsx)(cn, { message: _ }),
			/* @__PURE__ */ (0, H.jsx)(tr, {
				locale: e,
				job: t,
				band: _,
				onOpenJob: u
			}),
			/* @__PURE__ */ (0, H.jsx)(Zn, {
				locale: e,
				job: t
			}),
			t.errors.length === 0 ? null : /* @__PURE__ */ (0, H.jsx)(on, { message: t.errors.map((t) => Yt(e, t)).join(" ") }),
			/* @__PURE__ */ (0, H.jsx)("div", {
				className: "uam-tabs",
				children: Wn.map((n) => /* @__PURE__ */ (0, H.jsx)("button", {
					type: "button",
					className: "uam-tab",
					"data-filter": n,
					"data-on": n === r ? "true" : void 0,
					"aria-pressed": n === r,
					onClick: () => {
						h(null), i(n);
					},
					children: `${B(e, Gn[n])}${$n(t, n, f.length)}`
				}, n))
			}),
			r === "ATTENTION" ? /* @__PURE__ */ (0, H.jsx)(Vn, {
				locale: e,
				model: d ?? {
					records: {
						items: [],
						page: 1,
						pageSize: 50,
						total: 0
					},
					idTypes: [],
					error: null,
					preview: { items: [] },
					previewRefreshing: !1,
					submitBusy: !1,
					submitError: null,
					duplicateJobId: null,
					onSave: () => Promise.reject(/* @__PURE__ */ Error("Needs Fix fixture is not configured.")),
					onDelete: () => Promise.reject(/* @__PURE__ */ Error("Needs Fix fixture is not configured.")),
					onPage: () => void 0,
					onRefreshPreview: () => Promise.resolve(!1),
					onSubmitCorrections: () => Promise.resolve(null),
					onOpenJob: () => void 0
				}
			}) : r === "DELETED" ? /* @__PURE__ */ (0, H.jsx)(Un, {
				locale: e,
				records: f,
				onRestore: p
			}) : n === null ? /* @__PURE__ */ (0, H.jsx)(rn, {
				label: _ === "" ? B(e, "results.loadingRecords") : _,
				detail: B(e, "results.validating.detail")
			}) : n.items.length === 0 ? /* @__PURE__ */ (0, H.jsx)(an, { message: B(e, "results.empty") }) : /* @__PURE__ */ (0, H.jsxs)(H.Fragment, { children: [/* @__PURE__ */ (0, H.jsx)(sn, {
				caption: t.fileName,
				columns: y,
				rows: n.items.map((t) => ir(e, t, m === t.rowNumber, () => {
					h(m === t.rowNumber ? null : t.rowNumber);
				}, u))
			}), /* @__PURE__ */ (0, H.jsx)(ln, {
				page: n.page,
				pageSize: n.pageSize,
				total: n.total,
				locale: e,
				onPage: (e) => {
					h(null), a(e);
				}
			})] }),
			r === "ATTENTION" || r === "DELETED" ? null : /* @__PURE__ */ (0, H.jsxs)("div", {
				className: "uam-actions",
				children: [/* @__PURE__ */ (0, H.jsx)("button", {
					type: "button",
					"data-action": "report",
					disabled: !v,
					onClick: o,
					children: B(e, "results.downloadReport")
				}), /* @__PURE__ */ (0, H.jsx)("button", {
					type: "button",
					"data-action": "another",
					onClick: s,
					children: B(e, "results.uploadAnother")
				})]
			})
		]
	});
}
var or = [".csv", ".xlsx"], sr = [
	"utrade",
	"subs8",
	"deltacfd",
	"fnz"
];
function cr(e) {
	let t = e.lastIndexOf(".");
	return t === -1 ? "" : e.slice(t).toLowerCase();
}
function lr(e) {
	let t = cr(e.name);
	return t === ".csv" ? "csv" : t === ".xlsx" ? "xlsx" : null;
}
function ur({ locale: e, limits: t, onSubmit: n, busy: r, error: i, progress: a }) {
	let [o, s] = (0, c.useState)(null), [l, u] = (0, c.useState)(""), [d, f] = (0, c.useState)(""), [p, m] = (0, c.useState)(null), [h, g] = (0, c.useState)(null), [_, v] = (0, c.useState)(null), y = o === null ? null : lr(o), b = t === null ? [] : t.filter((e) => y === null || e.format === y);
	function x(t) {
		if (!(r || t === void 0)) {
			if (lr(t) === null) {
				s(null), m(B(e, "upload.invalid.extension"));
				return;
			}
			s(t), m(null);
		}
	}
	function S() {
		s(null), m(null);
	}
	function C(t) {
		t.preventDefault();
		let r = o === null ? B(e, "upload.invalid.noFile") : null, i = d === "" ? B(e, "upload.invalid.noSourceSystem") : null, a = l.trim() === "" ? B(e, "upload.invalid.noReason") : l.length > 500 ? B(e, "upload.invalid.reasonTooLong") : null;
		m(r), g(i), v(a), r === null && i === null && a === null && o !== null && d !== "" && n(o, l, d);
	}
	let w = a === null ? null : B(e, "upload.progress", {
		percent: a.percent,
		sent: Zt(a.sent),
		total: Zt(a.total)
	});
	return /* @__PURE__ */ (0, H.jsxs)("form", {
		className: "uam-upload",
		onSubmit: C,
		noValidate: !0,
		children: [
			/* @__PURE__ */ (0, H.jsx)("h2", {
				className: "uam-upload-heading",
				children: B(e, "upload.heading")
			}),
			o === null ? /* @__PURE__ */ (0, H.jsxs)("div", {
				className: "uam-drop",
				"data-invalid": p === null ? void 0 : "true",
				onDragOver: (e) => {
					e.preventDefault();
				},
				onDrop: (e) => {
					e.preventDefault(), x(e.dataTransfer.files[0]);
				},
				children: [
					/* @__PURE__ */ (0, H.jsx)("b", { children: B(e, "upload.drop") }),
					/* @__PURE__ */ (0, H.jsxs)("label", {
						className: "uam-browse",
						children: [B(e, "upload.browse"), /* @__PURE__ */ (0, H.jsx)("input", {
							type: "file",
							className: "uam-visually-hidden",
							accept: or.join(","),
							disabled: r,
							"aria-invalid": p !== null || void 0,
							"aria-describedby": p === null ? void 0 : "uam-file-problem",
							onChange: (e) => {
								x(e.target.files?.[0]);
							}
						})]
					}),
					/* @__PURE__ */ (0, H.jsx)("span", {
						className: "uam-limits",
						children: B(e, "upload.accepted")
					}),
					b.map((t) => /* @__PURE__ */ (0, H.jsx)("span", {
						className: "uam-limits",
						children: B(e, `upload.limit.${t.format}`, {
							maxBytes: Zt(t.maxBytes),
							maxRows: V(t.maxRows)
						})
					}, t.format))
				]
			}) : /* @__PURE__ */ (0, H.jsxs)("div", {
				className: "uam-filechip",
				children: [/* @__PURE__ */ (0, H.jsxs)("span", { children: [
					/* @__PURE__ */ (0, H.jsx)("b", { children: o.name }),
					" · ",
					Zt(o.size)
				] }), /* @__PURE__ */ (0, H.jsx)("button", {
					type: "button",
					disabled: r,
					onClick: S,
					children: B(e, "upload.remove")
				})]
			}),
			o === null ? null : b.map((t) => /* @__PURE__ */ (0, H.jsx)("span", {
				className: "uam-limits",
				children: B(e, `upload.limit.${t.format}`, {
					maxBytes: Zt(t.maxBytes),
					maxRows: V(t.maxRows)
				})
			}, t.format)),
			p === null ? null : /* @__PURE__ */ (0, H.jsx)("p", {
				className: "uam-inline-error",
				id: "uam-file-problem",
				role: "alert",
				children: p
			}),
			/* @__PURE__ */ (0, H.jsxs)("label", {
				className: "uam-field",
				htmlFor: "uam-upload-source-system",
				children: [/* @__PURE__ */ (0, H.jsxs)("span", {
					className: "uam-flabel",
					children: [
						B(e, "upload.sourceSystem.label"),
						" ",
						/* @__PURE__ */ (0, H.jsx)("span", {
							"aria-hidden": "true",
							children: "*"
						})
					]
				}), /* @__PURE__ */ (0, H.jsxs)("select", {
					id: "uam-upload-source-system",
					required: !0,
					disabled: r,
					value: d,
					"data-placeholder": d === "" ? "true" : void 0,
					"aria-invalid": h !== null || void 0,
					"aria-describedby": h === null ? void 0 : "uam-source-system-problem",
					onChange: (e) => {
						f(e.target.value);
					},
					children: [/* @__PURE__ */ (0, H.jsx)("option", {
						value: "",
						disabled: !0,
						children: B(e, "upload.sourceSystem.placeholder")
					}), sr.map((t) => /* @__PURE__ */ (0, H.jsx)("option", {
						value: t,
						children: B(e, `upload.sourceSystem.option.${t}`)
					}, t))]
				})]
			}),
			h === null ? null : /* @__PURE__ */ (0, H.jsx)("p", {
				className: "uam-inline-error",
				id: "uam-source-system-problem",
				role: "alert",
				children: h
			}),
			/* @__PURE__ */ (0, H.jsxs)("label", {
				className: "uam-field",
				htmlFor: "uam-upload-reason",
				children: [
					/* @__PURE__ */ (0, H.jsxs)("span", {
						className: "uam-flabel",
						children: [
							B(e, "upload.reason.label"),
							" ",
							/* @__PURE__ */ (0, H.jsx)("span", {
								"aria-hidden": "true",
								children: "*"
							})
						]
					}),
					/* @__PURE__ */ (0, H.jsx)("textarea", {
						id: "uam-upload-reason",
						required: !0,
						disabled: r,
						value: l,
						placeholder: B(e, "upload.reason.placeholder"),
						"aria-invalid": _ !== null || void 0,
						"aria-describedby": _ === null ? void 0 : "uam-reason-problem",
						onChange: (e) => {
							u(e.target.value);
						}
					}),
					/* @__PURE__ */ (0, H.jsx)("span", {
						className: "uam-counter",
						children: B(e, "upload.reason.counter", {
							used: l.length,
							max: 500
						})
					})
				]
			}),
			_ === null ? null : /* @__PURE__ */ (0, H.jsx)("p", {
				className: "uam-inline-error",
				id: "uam-reason-problem",
				role: "alert",
				children: _
			}),
			a === null || w === null ? null : /* @__PURE__ */ (0, H.jsxs)("div", {
				className: "uam-progress",
				role: "progressbar",
				"aria-label": w,
				"aria-valuemin": 0,
				"aria-valuemax": 100,
				"aria-valuenow": a.percent,
				children: [/* @__PURE__ */ (0, H.jsx)("div", {
					className: "uam-track",
					children: /* @__PURE__ */ (0, H.jsx)("span", { style: { width: `${String(a.percent)}%` } })
				}), /* @__PURE__ */ (0, H.jsx)("span", {
					className: "uam-limits",
					children: w
				})]
			}),
			i,
			/* @__PURE__ */ (0, H.jsx)("button", {
				type: "submit",
				className: "uam-submit",
				disabled: r,
				children: r ? B(e, "upload.submitting") : B(e, "upload.submit")
			})
		]
	});
}
//#endregion
//#region src/app/App.tsx
var dr = 50, fr = 20;
function pr(e, t) {
	return t instanceof R ? Yt(e, {
		code: t.envelope.code,
		message: t.envelope.message
	}) : B(e, "error.INTERNAL_ERROR");
}
function mr(e, t) {
	return t === null ? e === "results" ? "dashboard" : e : "results";
}
function hr({ activeView: e, locale: t, onView: n }) {
	let r = (0, c.useRef)(null), i = (0, c.useRef)(null), a = {
		dashboard: r,
		upload: i
	};
	function o(e, t) {
		let r = e.key === "Home" ? "dashboard" : e.key === "End" ? "upload" : e.key === "ArrowLeft" || e.key === "ArrowRight" ? t === "dashboard" ? "upload" : "dashboard" : null;
		r !== null && (e.preventDefault(), n(r), a[r].current?.focus({ preventScroll: !0 }));
	}
	return /* @__PURE__ */ (0, H.jsx)("nav", {
		className: "uam-view-tabs",
		"aria-label": B(t, "navigation.label"),
		children: /* @__PURE__ */ (0, H.jsxs)("div", {
			role: "tablist",
			"aria-label": B(t, "navigation.label"),
			children: [/* @__PURE__ */ (0, H.jsx)("button", {
				ref: r,
				id: "uam-view-jobs-tab",
				type: "button",
				role: "tab",
				className: "uam-view-tab",
				"aria-selected": e === "dashboard",
				"aria-controls": "uam-view-dashboard-panel",
				tabIndex: e === "dashboard" ? 0 : -1,
				onClick: () => {
					n("dashboard");
				},
				onKeyDown: (e) => {
					o(e, "dashboard");
				},
				children: B(t, "navigation.jobs")
			}), /* @__PURE__ */ (0, H.jsx)("button", {
				ref: i,
				id: "uam-view-upload-tab",
				type: "button",
				role: "tab",
				className: "uam-view-tab",
				"aria-selected": e === "upload",
				"aria-controls": "uam-view-upload-panel",
				tabIndex: e === "upload" ? 0 : -1,
				onClick: () => {
					n("upload");
				},
				onKeyDown: (e) => {
					o(e, "upload");
				},
				children: B(t, "navigation.upload")
			})]
		})
	});
}
function gr({ client: e, locale: t, jobId: n, onBulkCompleted: r, onUploadAnother: i, onBackToJobs: a, onOpenJob: o }) {
	let [s, l] = (0, c.useState)("ALL"), [u, d] = (0, c.useState)(1), [f, p] = (0, c.useState)(null), [m, h] = (0, c.useState)(null), [g, _] = (0, c.useState)([]), [v, y] = (0, c.useState)(null), [b, x] = (0, c.useState)(null), [S, C] = (0, c.useState)(!1), [w, T] = (0, c.useState)(!1), [E, D] = (0, c.useState)(null), [O, k] = (0, c.useState)(null), [A, ee] = (0, c.useState)([]), [j, te] = (0, c.useState)(null), M = (0, c.useRef)(0), N = Mt({
		client: e,
		jobId: n,
		filter: s === "ATTENTION" || s === "DELETED" || s === "NEEDS_FIX" || s === "SENT" || s === "RESOLVED" || s === "AWAITING_REVIEW" || s === "INVESTIGATE" || s === "DISMISSED" ? "ALL" : s,
		page: u,
		pageSize: dr,
		onCompleted: r
	}), ne = (0, c.useCallback)(async () => {
		te(null);
		try {
			ee(await e.listDeletedRecords(n));
		} catch (e) {
			te(pr(t, e));
		}
	}, [
		e,
		n,
		t
	]), re = (0, c.useCallback)(async () => {
		C(!0), D(null), k(null);
		try {
			return x(await e.getCorrectionsPreview(n)), !0;
		} catch {
			return D(B(t, "error.INTERNAL_ERROR")), !1;
		} finally {
			C(!1);
		}
	}, [
		e,
		n,
		t
	]);
	(0, c.useEffect)(() => {
		ne();
	}, [ne]), (0, c.useEffect)(() => {
		if (s !== "ATTENTION") return;
		let r = !0;
		return M.current += 1, h(null), y(null), C(!0), Promise.all([
			e.listNeedsFixRecords(n, {
				page: 1,
				pageSize: dr
			}),
			e.getIdTypes(),
			e.getCorrectionsPreview(n)
		]).then(([e, t, n]) => {
			r && (h(e), _(t.items), x(n));
		}).catch((e) => {
			r && y(pr(t, e));
		}).finally(() => {
			r && C(!1);
		}), () => {
			r = !1;
		};
	}, [
		e,
		s,
		n,
		t
	]);
	let ie = (0, c.useCallback)(async (r) => {
		M.current += 1;
		let i = M.current;
		try {
			let t = await e.listNeedsFixRecords(n, {
				page: r,
				pageSize: dr
			}), a = Math.max(1, Math.ceil(t.total / t.pageSize));
			t.items.length === 0 && r > a && (t = await e.listNeedsFixRecords(n, {
				page: a,
				pageSize: dr
			})), i === M.current && h(t);
		} catch (e) {
			i === M.current && y(pr(t, e));
		}
	}, [
		e,
		n,
		t
	]), P = (0, c.useCallback)((e) => {
		l(e), d(1);
	}, []), ae = (0, c.useCallback)(async (r, i) => {
		y(null);
		try {
			let t = await e.saveRecordFix(n, r, i);
			return h((e) => e === null ? null : {
				...e,
				items: e.items.map((e) => e.rowNumber === r ? t : e)
			}), await re(), t;
		} catch (e) {
			throw y(pr(t, e)), e;
		}
	}, [
		e,
		n,
		t,
		re
	]), oe = (0, c.useCallback)(async (r) => {
		y(null);
		try {
			let t = await e.deleteRecord(n, r);
			return h((e) => e === null ? null : {
				...e,
				items: e.items.filter((e) => e.rowNumber !== r),
				total: Math.max(0, e.total - 1)
			}), ne(), await re(), await ie(m?.page ?? 1), t;
		} catch (e) {
			throw y(pr(t, e)), e;
		}
	}, [
		e,
		n,
		ie,
		t,
		m?.page,
		re,
		ne
	]), se = (0, c.useCallback)(async (r) => {
		te(null);
		try {
			await e.restoreRecord(n, r), ee((e) => e.filter((e) => e.rowNumber !== r)), await re();
		} catch (e) {
			throw te(pr(t, e)), e;
		}
	}, [
		e,
		n,
		t,
		re
	]), ce = (0, c.useCallback)(async (r) => {
		if (r.length === 0) return null;
		T(!0), D(null), k(null);
		try {
			return (await e.submitCorrections(n, r)).jobId;
		} catch (e) {
			if (e instanceof R && e.status === 409 && (e.envelope.code === "ROWS_NOT_SUBMITTABLE" || e.envelope.code === "DUPLICATE_CORRECTION")) {
				if (await re(), D(pr(t, e)), e.envelope.code === "DUPLICATE_CORRECTION") {
					let t = e.envelope.params?.existingJobId;
					typeof t == "string" && t !== "" && k(t);
				}
			} else D(B(t, "error.INTERNAL_ERROR"));
			return null;
		} finally {
			T(!1);
		}
	}, [
		e,
		n,
		t,
		re
	]), le = (0, c.useCallback)(() => {
		p(null), e.downloadRejectionReport(n).then((e) => {
			let n = URL.createObjectURL(e.blob), r = document.createElement("a");
			r.href = n, r.download = e.fileName ?? B(t, "results.rejectionReportFilename"), r.click(), globalThis.setTimeout(() => {
				URL.revokeObjectURL(n);
			}, 0);
		}).catch((e) => {
			e instanceof R && e.status === 401 || p(e instanceof R ? Yt(t, {
				code: e.envelope.code,
				message: e.envelope.message
			}) : B(t, "error.INTERNAL_ERROR"));
		});
	}, [
		e,
		n,
		t
	]), ue = N.error === null ? null : N.error instanceof R ? Yt(t, {
		code: N.error.envelope.code,
		message: N.error.envelope.message
	}) : B(t, "error.INTERNAL_ERROR");
	return /* @__PURE__ */ (0, H.jsxs)(H.Fragment, { children: [
		ue === null ? null : /* @__PURE__ */ (0, H.jsx)(on, { message: ue }),
		f === null ? null : /* @__PURE__ */ (0, H.jsx)(on, { message: f }),
		s === "DELETED" && j !== null ? /* @__PURE__ */ (0, H.jsx)(on, { message: j }) : null,
		/* @__PURE__ */ (0, H.jsx)(ar, {
			locale: t,
			job: N.job,
			records: N.records,
			filter: s,
			onFilter: P,
			onPage: d,
			onDownloadReport: le,
			onUploadAnother: i,
			onBackToJobs: a,
			onOpenJob: o,
			needsFix: {
				records: m,
				idTypes: g,
				error: v,
				preview: b,
				previewRefreshing: S,
				submitBusy: w,
				submitError: E,
				duplicateJobId: O,
				onSave: ae,
				onDelete: oe,
				onPage: (e) => {
					ie(e);
				},
				onRefreshPreview: re,
				onSubmitCorrections: ce,
				onOpenJob: o
			},
			deletedRecords: A,
			onRestoreDeleted: se
		})
	] });
}
function _r({ client: e, locale: t, enabled: n, onOpenJob: r, onUpload: i }) {
	let [a, o] = (0, c.useState)("ALL"), [s, l] = (0, c.useState)(1), u = Pt({
		client: e,
		enabled: n,
		filter: a,
		page: s,
		pageSize: fr
	}), d = (0, c.useCallback)((e) => {
		o(e), l(1);
	}, []), f = u.error === null ? null : u.error instanceof R ? Yt(t, {
		code: u.error.envelope.code,
		message: u.error.envelope.message
	}) : B(t, "error.INTERNAL_ERROR"), p = u.error instanceof R ? u.error.envelope.traceId : void 0;
	return /* @__PURE__ */ (0, H.jsx)(_n, {
		locale: t,
		jobs: u.jobs,
		error: f,
		...p === void 0 ? {} : { traceId: p },
		polling: u.polling,
		filter: a,
		page: s,
		onFilter: d,
		onPage: l,
		onOpenJob: r,
		onUpload: i,
		onRetry: u.retry
	});
}
function vr({ client: e, locale: t, view: n, viewRevision: r, jobId: i, hasToken: a, onBulkSubmitted: o, onBulkCompleted: s }) {
	let [l, u] = (0, c.useState)(i), [d, f] = (0, c.useState)(mr(n, i)), p = (0, c.useRef)(null), m = (0, c.useRef)(d);
	(0, c.useEffect)(() => {
		u(i), f(mr(n, i));
	}, [
		i,
		n,
		r
	]);
	let h = Qt({
		client: e,
		locale: t,
		onSubmitted: (0, c.useCallback)((e) => {
			u(e.jobId), f("results"), o(e);
		}, [o])
	}), g = h.failure?.existingJobId, _ = h.failure === null ? null : /* @__PURE__ */ (0, H.jsx)(on, {
		message: h.failure.message,
		...h.failure.traceId === void 0 ? {} : { traceId: h.failure.traceId },
		...h.failure.actionLabel === void 0 ? {} : { actionLabel: h.failure.actionLabel },
		...g === void 0 ? h.failure.actionLabel === void 0 ? {} : { onAction: h.cancel } : { onAction: () => {
			u(g), f("results");
		} }
	}), v = (0, c.useCallback)(() => {
		h.cancel(), u(null), f("upload");
	}, [h.cancel]), y = (0, c.useCallback)((e) => {
		u(e), f("results");
	}, []), b = (0, c.useCallback)(() => {
		h.cancel(), u(null), f("dashboard");
	}, [h.cancel]), x = (0, c.useCallback)((e) => {
		e === "dashboard" && h.cancel(), u(null), f(e);
	}, [h.cancel]);
	(0, c.useEffect)(() => {
		if (m.current === d) return;
		m.current = d;
		let e = d === "results" ? ".uam-back" : d === "upload" ? "#uam-view-upload-tab" : "#uam-view-jobs-tab";
		p.current?.querySelector(e)?.focus({ preventScroll: !0 });
	}, [d]);
	let S = d === "upload" ? "upload" : "dashboard";
	return /* @__PURE__ */ (0, H.jsx)("div", {
		ref: p,
		className: "uam-root",
		lang: t,
		"data-view": d,
		"data-job": a ? i ?? void 0 : void 0,
		"data-state": a ? "ready" : "awaiting-token",
		children: a ? d === "results" && l !== null ? /* @__PURE__ */ (0, H.jsx)(gr, {
			client: e,
			locale: t,
			jobId: l,
			onBulkCompleted: s,
			onUploadAnother: v,
			onBackToJobs: b,
			onOpenJob: y
		}, l) : /* @__PURE__ */ (0, H.jsxs)(H.Fragment, { children: [/* @__PURE__ */ (0, H.jsx)(hr, {
			activeView: S,
			locale: t,
			onView: x
		}), /* @__PURE__ */ (0, H.jsx)("div", {
			id: `uam-view-${S}-panel`,
			role: "tabpanel",
			"aria-labelledby": S === "dashboard" ? "uam-view-jobs-tab" : "uam-view-upload-tab",
			children: S === "upload" ? /* @__PURE__ */ (0, H.jsx)(ur, {
				locale: t,
				limits: null,
				onSubmit: h.submit,
				busy: h.status === "uploading",
				error: _,
				progress: h.progress
			}) : /* @__PURE__ */ (0, H.jsx)(_r, {
				client: e,
				locale: t,
				enabled: a,
				onOpenJob: y,
				onUpload: () => {
					x("upload");
				}
			})
		})] }) : /* @__PURE__ */ (0, H.jsx)(rn, { label: B(t, "error.sessionExpired") })
	});
}
//#endregion
//#region src/types/element.ts
var yr = [
	"dashboard",
	"upload",
	"results"
], br = "dashboard", xr = "/uam/v1";
//#endregion
//#region src/element/emit.ts
function Sr(e, t, n) {
	e.dispatchEvent(new CustomEvent(t, {
		bubbles: !0,
		composed: !0,
		detail: n
	}));
}
//#endregion
//#region src/element/styles.css?inline
var Cr = ":host{--uam-ink:#10222a;--uam-ink-2:#4b6069;--uam-ink-3:#647a83;--uam-line:#e2e9ec;--uam-line-soft:#edf2f4;--uam-line-strong:#cbd7db;--uam-accent:#0d6b62;--uam-accent-ink:#fff;--uam-accent-soft:#e8f3f1;--uam-ok:#10664a;--uam-ok-bg:#e7f4ef;--uam-bad:#a32f22;--uam-bad-bg:#fdecea;--uam-bad-row:#fef7f6;--uam-bad-surface:#fff2f0;--uam-wait:#8a5a12;--uam-wait-bg:#fbf1de;--uam-neutral-bg:#edf2f4;--uam-band:#eef4f5;--uam-drop-bg:#f7fafb;--uam-surface:#fff;--uam-dialog-backdrop:#eef4f5e6;--uam-dialog-shadow:0 14px 36px #10222a29;--uam-r:10px;--uam-r-sm:8px;--uam-r-pill:999px;--uam-fs:14px;--uam-row-pad:11px 13px;--uam-head-pad:9px 13px;--uam-gap:18px;--uam-focus:#0d6b62;--uam-focus-ring:0 0 0 3px #0d6b6247;color:var(--uam-ink);font-family:system-ui,-apple-system,Segoe UI,sans-serif;font-size:var(--uam-fs);line-height:1.5;display:block;position:relative}:host([hidden]){display:none}.uam-badge{border-radius:var(--uam-r-pill);white-space:nowrap;padding:3px 10px;font-size:.75rem;font-weight:600;display:inline-block}.uam-badge[data-tone=ok]{background:var(--uam-ok-bg);color:var(--uam-ok)}.uam-badge[data-tone=bad]{background:var(--uam-bad-bg);color:var(--uam-bad)}.uam-badge[data-tone=wait]{background:var(--uam-wait-bg);color:var(--uam-wait)}.uam-badge[data-tone=new]{background:var(--uam-accent);color:var(--uam-accent-ink)}.uam-badge[data-tone=neutral]{background:var(--uam-neutral-bg);color:var(--uam-ink-2)}.uam-live,.uam-visually-hidden{clip:rect(0 0 0 0);white-space:nowrap;border:0;width:1px;height:1px;margin:-1px;padding:0;position:absolute;overflow:hidden}.uam-loading{text-align:center;padding:22px 4px}.uam-loading-label{margin:0 0 4px;font-weight:600}.uam-loading-detail{color:var(--uam-ink-2);margin:0;font-size:.85rem}.uam-empty{text-align:center;color:var(--uam-ink-2);padding:22px 4px}.uam-error{border-left:3px solid var(--uam-bad);background:var(--uam-bad-bg);border-radius:0 7px 7px 0;padding:11px 13px}.uam-error p{margin:0 0 4px}.uam-trace{font-family:ui-monospace,monospace;font-size:.85rem}.uam-tablewrap{overflow-x:auto}.uam-table{border-collapse:collapse;width:100%;font-size:.85rem}.uam-table caption{text-align:left;color:var(--uam-ink-2);padding:0 0 8px;font-size:.8rem}.uam-table th{text-align:left;letter-spacing:.09em;text-transform:uppercase;color:var(--uam-ink-3);padding:var(--uam-head-pad);background:var(--uam-drop-bg);border-bottom:1px solid var(--uam-line-strong);white-space:nowrap;font-size:.7rem;font-weight:500}.uam-table td{padding:var(--uam-row-pad);border-bottom:1px solid var(--uam-line);vertical-align:top}.uam-table tr[data-tone=bad] td{background:var(--uam-bad-row)}.uam-table tr.uam-expansion td{color:var(--uam-bad);padding-top:0;font-size:.82rem}.uam-table tr.uam-detailrow td{background:var(--uam-drop-bg);padding:0 13px 13px}.uam-deleted-records{margin-top:var(--uam-gap)}.uam-deleted-records .uam-tablewrap{border:1px solid var(--uam-line);border-radius:var(--uam-r);background:var(--uam-surface)}.uam-deleted-records .uam-table caption{padding:14px 16px 10px;font-weight:700}.uam-deleted-name,.uam-deleted-when{flex-direction:column;gap:3px;min-width:0;display:flex}.uam-deleted-name small,.uam-deleted-when small{color:var(--uam-ink-3);font-size:.75rem}.uam-deleted-name small{max-width:46rem}.uam-deleted-records td:last-child{white-space:nowrap;text-align:right;width:1%}.uam-deleted-records td:last-child button{border:1px solid var(--uam-line-strong);border-radius:var(--uam-r-sm);background:var(--uam-surface);color:var(--uam-ink);font:inherit;padding:7px 12px}.uam-deleted-records td:last-child button:disabled{background:var(--uam-line-soft);color:var(--uam-ink-3)}.uam-pagination{align-items:center;gap:12px;padding:10px 0;font-size:.85rem;display:flex}.uam-pagination button{border:1px solid var(--uam-line-strong);background:0 0;border-radius:6px;padding:5px 12px}.uam-pagination button:disabled{color:var(--uam-ink-3)}.uam-back{font:inherit;cursor:pointer;color:var(--uam-accent);background:0 0;border:0;align-self:flex-start;padding:2px 0;font-size:.83rem}.uam-view-tabs{margin-bottom:var(--uam-gap);border-bottom:1px solid var(--uam-line-strong)}.uam-view-tabs [role=tablist]{gap:28px;display:flex}.uam-view-tab{min-height:48px;color:var(--uam-ink-3);font:inherit;cursor:pointer;background:0 0;border:0;padding:0 2px;font-weight:600;position:relative}.uam-view-tab[aria-selected=true]{color:var(--uam-accent)}.uam-view-tab[aria-selected=true]:after{content:\"\";background:var(--uam-accent);border-radius:3px 3px 0 0;height:3px;position:absolute;bottom:-1px;left:0;right:0}.uam-upload{flex-direction:column;gap:12px;display:flex}.uam-upload-heading{margin:0;font-size:1.2rem}.uam-drop{border:2px dashed var(--uam-line-strong);text-align:center;border-radius:8px;flex-direction:column;align-items:center;gap:8px;padding:24px 16px;display:flex}.uam-drop[data-invalid=true]{border-color:var(--uam-bad)}.uam-browse{border:1px solid var(--uam-accent);border-radius:var(--uam-r-sm);color:var(--uam-accent);cursor:pointer;padding:7px 16px;font-size:.86rem;font-weight:600;display:inline-block}.uam-browse:has(input:focus-visible){outline:2px solid var(--uam-focus);outline-offset:1px;box-shadow:var(--uam-focus-ring)}.uam-limits{color:var(--uam-ink-2);font-size:.8rem}.uam-filechip{border:1px solid var(--uam-line-strong);border-radius:7px;justify-content:space-between;align-items:center;gap:12px;padding:10px 12px;display:flex}.uam-field{flex-direction:column;gap:5px;display:flex}.uam-flabel{font-size:.85rem;font-weight:600}.uam-field textarea{border:1px solid var(--uam-line-strong);min-height:64px;font:inherit;resize:vertical;border-radius:7px;padding:9px 10px}.uam-field select{border:1px solid var(--uam-line-strong);font:inherit;background:var(--uam-surface);color:var(--uam-ink);cursor:pointer;border-radius:7px;padding:9px 10px}.uam-field select[data-placeholder=true]{color:var(--uam-ink-3)}.uam-field select:disabled{background:var(--uam-line-soft);color:var(--uam-ink-3);cursor:default}.uam-counter{color:var(--uam-ink-3);text-align:right;font-variant-numeric:tabular-nums;font-size:.75rem}.uam-inline-error{color:var(--uam-bad);margin:0;font-size:.82rem}.uam-inline-error:empty{display:none}.uam-progress{flex-direction:column;gap:6px;display:flex}.uam-track{background:var(--uam-line-soft);border-radius:3px;height:6px;overflow:hidden}.uam-track span{background:var(--uam-accent);height:100%;display:block}.uam-submit{background:var(--uam-accent);color:var(--uam-accent-ink);font:inherit;border:0;border-radius:7px;align-self:flex-start;padding:9px 20px;font-weight:600}.uam-submit:disabled{background:var(--uam-line-soft);color:var(--uam-ink-3)}.uam-results{flex-direction:column;gap:12px;display:flex}.uam-band{background:var(--uam-band);border-radius:8px;flex-wrap:wrap;justify-content:space-between;align-items:center;gap:8px 16px;padding:10px 13px;font-size:.85rem;display:flex}.uam-band-copy{flex-direction:column;gap:2px;min-width:0;display:flex}.uam-results-header{flex-direction:column;gap:10px;display:flex}.uam-delivery-failure{border:2px solid var(--uam-bad);background:var(--uam-bad-surface);border-radius:8px;padding:12px 14px}.uam-delivery-failure h3,.uam-delivery-failure p{margin:0}.uam-delivery-failure h3{font-size:.95rem}.uam-delivery-failure p+p{margin-top:4px}.uam-fname{margin:0;font-size:.95rem;font-weight:600}.uam-prog{color:var(--uam-ink-2);font-variant-numeric:tabular-nums}.uam-job-meta,.uam-job-counts,.uam-submitted-values{margin:0}.uam-job-meta,.uam-job-counts{grid-template-columns:repeat(auto-fit,minmax(140px,1fr));gap:8px 16px;display:grid}.uam-job-meta>div,.uam-job-counts>div,.uam-submitted-values>div{min-width:0}.uam-job-meta dt,.uam-job-counts dt,.uam-submitted-values dt{color:var(--uam-ink-2);font-size:.75rem}.uam-job-meta dd,.uam-job-counts dd,.uam-submitted-values dd{overflow-wrap:anywhere;margin:2px 0 0}.uam-job-counts{border:1px solid var(--uam-line);font-variant-numeric:tabular-nums;border-radius:8px;padding:10px 13px}.uam-job-reason{grid-column:1/-1}.uam-submitted-values{flex-direction:column;gap:5px;display:flex}.uam-muted{color:var(--uam-ink-3)}.uam-tabs{flex-wrap:wrap;gap:6px;display:flex}.uam-tab{border:1px solid var(--uam-line-strong);font:inherit;color:var(--uam-ink-2);background:0 0;border-radius:14px;padding:4px 12px;font-size:.8rem}.uam-tab[data-on=true]{background:var(--uam-accent);border-color:var(--uam-accent);color:var(--uam-accent-ink);font-weight:600}.uam-namebtn{color:var(--uam-accent);font:inherit;text-align:left;cursor:pointer;background:0 0;border:0;flex-direction:column;align-items:flex-start;gap:1px;padding:0;font-weight:600;display:inline-flex}.uam-namebtn small{color:var(--uam-ink-2);font-size:.75rem;font-weight:400}.uam-namebtn[data-fallback=true]{color:var(--uam-ink-2)}.uam-namebtn:focus-visible{outline:2px solid var(--uam-focus);outline-offset:3px;box-shadow:var(--uam-focus-ring)}.uam-detail{border-top:1px solid var(--uam-line);grid-template-columns:repeat(auto-fit,minmax(210px,1fr));gap:16px;padding:13px;display:grid}.uam-detail h3{margin:0 0 8px;font-size:.8rem}.uam-detail-badges{flex-wrap:wrap;gap:6px;display:flex}.uam-detail-error{color:var(--uam-bad);flex-direction:column;gap:2px;margin:8px 0 0;display:flex}.uam-detail-error strong{font-size:.75rem}.uam-detail-list{grid-template-columns:repeat(2,minmax(0,1fr));gap:6px 12px;margin:0;display:grid}.uam-detail-list div{min-width:0}.uam-detail-list dt{color:var(--uam-ink-2);font-size:.75rem}.uam-detail-list dd{overflow-wrap:anywhere;margin:2px 0 0}.uam-secondary-action{border:1px solid var(--uam-line-strong);border-radius:var(--uam-r-sm);background:var(--uam-surface);min-height:38px;color:var(--uam-ink);font:inherit;white-space:nowrap;cursor:pointer;flex:none;justify-content:center;align-items:center;padding:7px 13px;font-weight:600;display:inline-flex}.uam-detail-lineage{border-top:1px solid var(--uam-line);justify-content:space-between;align-items:center;gap:12px;margin-top:12px;padding-top:12px;display:flex}.uam-detail-lineage-copy{min-width:0}.uam-detail-lineage-copy strong{font-size:.78rem;display:block}.uam-detail-lineage-copy span{color:var(--uam-ink-3);margin-top:2px;font-size:.72rem;display:block}.uam-updated{color:var(--uam-ink-2);font-size:.82rem}.uam-actions{flex-wrap:wrap;gap:10px;display:flex}.uam-actions button{border:1px solid var(--uam-line-strong);font:inherit;background:0 0;border-radius:7px;padding:8px 16px}.uam-actions button:disabled{color:var(--uam-ink-3)}.uam-needs-fix{border:1px solid var(--uam-line);border-radius:var(--uam-r);grid-template-columns:268px minmax(0,1fr);display:grid;overflow:hidden}.uam-fix-submit{border-bottom:1px solid var(--uam-line-strong);background:var(--uam-band);flex-wrap:wrap;grid-column:1/-1;justify-content:space-between;align-items:center;gap:12px 18px;padding:13px 16px;display:flex}.uam-fix-submit-copy{min-width:0}.uam-fix-submit-copy h3{margin:0;font-size:.9rem}.uam-fix-submit-copy p{color:var(--uam-ink-2);margin:2px 0 0;font-size:.75rem}.uam-fix-submit>.uam-error{flex-basis:100%}.uam-fix-queue{border-right:1px solid var(--uam-line-strong);background:var(--uam-drop-bg);flex-direction:column;min-block-size:0;display:flex}.uam-fix-queue-header{border-bottom:1px solid var(--uam-line);background:var(--uam-drop-bg);flex:none;justify-content:space-between;align-items:center;gap:12px;padding:14px 16px;display:flex}.uam-fix-queue-header h3{margin:0;font-size:.84rem}.uam-fix-queue-header span{color:var(--uam-ink-3);white-space:nowrap;font-size:.72rem}.uam-fix-queue-scroll{overscroll-behavior:contain;scrollbar-gutter:stable;min-block-size:0;max-block-size:430px;overflow-y:auto}.uam-fix-queue-scroll button{border:0;border-top:1px solid var(--uam-line);width:100%;color:var(--uam-ink);text-align:left;font:inherit;cursor:pointer;background:0 0;flex-direction:column;gap:3px;padding:12px 14px 12px 17px;display:flex;position:relative}.uam-fix-queue-scroll button[aria-current=true]{background:var(--uam-accent-soft)}.uam-fix-queue-scroll button[aria-current=true]:before{content:\"\";background:var(--uam-accent);width:3px;position:absolute;inset:0 auto 0 0}.uam-fix-queue-scroll button[data-resolved=true]{color:var(--uam-ink-3)}.uam-fix-queue-scroll button[data-saved-with-issues=true]>small{color:var(--uam-bad)}.uam-fix-queue-scroll button>span,.uam-fix-queue-scroll button>small{color:var(--uam-ink-3);font-size:.75rem}.uam-fix-queue .uam-pagination{border-top:1px solid var(--uam-line);flex:none;justify-content:space-between;padding:10px 14px}.uam-fix-editor{min-width:0;padding:18px}.uam-cmp-note{background:var(--uam-wait-bg);border-radius:8px;padding:13px 15px}.uam-cmp-note h3{color:var(--uam-wait);letter-spacing:.07em;text-transform:uppercase;margin:0 0 5px;font-size:.74rem}.uam-cmp-note p{margin:0}.uam-fix-editor fieldset{border:0;min-width:0;margin:18px 0 0;padding:0}.uam-fix-editor legend{border-bottom:1px solid var(--uam-line);width:100%;padding:0 0 8px;font-weight:700}.uam-fix-grid{grid-template-columns:repeat(2,minmax(0,1fr));gap:13px 16px;padding-top:13px;display:grid}.uam-fix-field{flex-direction:column;gap:5px;min-width:0;display:flex}.uam-fix-field label{font-size:.8rem;font-weight:600}.uam-fix-field input,.uam-fix-field select{border:1px solid var(--uam-line-strong);border-radius:var(--uam-r-sm);background:var(--uam-surface);min-width:0;color:var(--uam-ink);font:inherit;padding:8px 9px}.uam-fix-field input::placeholder,.uam-fix-field select[data-placeholder=true]{color:var(--uam-ink-3)}.uam-fix-field :is(input,select)[data-edited=true]{border-color:var(--uam-accent);box-shadow:0 0 0 2px var(--uam-accent-soft)}.uam-fix-field :is(input,select)[aria-invalid=true]{border-color:var(--uam-bad);box-shadow:0 0 0 2px var(--uam-bad-bg)}.uam-country-code{text-transform:uppercase}.uam-edit-trace{color:var(--uam-ink-3);font-size:.74rem}.uam-field-hint{color:var(--uam-ink-2);font-size:.76rem}.uam-field-issue{color:var(--uam-bad);font-size:.76rem;font-weight:600}.uam-editor-note,.uam-editor-unavailable{border:1px solid var(--uam-line-strong);border-radius:var(--uam-r-sm);background:var(--uam-band);color:var(--uam-ink-2);margin:16px 0 0;padding:12px 14px}.uam-editor-unavailable p{margin:0}.uam-conflict{border:1px solid var(--uam-line-strong);background:var(--uam-bad-row);border-radius:8px;margin-top:12px;padding:12px}.uam-conflict h4{margin:0}.uam-conflict>p{color:var(--uam-ink-2);margin:4px 0 0;font-size:.8rem}.uam-conflict-candidates{flex-direction:column;gap:8px;margin-top:10px;display:flex}.uam-candidate{background:var(--uam-surface);border-radius:7px;grid-template-columns:minmax(0,1fr) auto auto;align-items:center;gap:10px;padding:9px;display:grid}.uam-candidate[data-removed=true]{background:var(--uam-bad-bg)}.uam-candidate[data-removed=true] del{color:var(--uam-bad)}.uam-candidate-copy{flex-direction:column;gap:2px;min-width:0;display:flex}.uam-candidate-copy :is(strong,del){text-overflow:ellipsis;white-space:nowrap;overflow:hidden}.uam-candidate-copy span{color:var(--uam-ink-3);font-size:.74rem}.uam-preferred-choice{align-items:center;gap:5px;font-size:.75rem;display:inline-flex}.uam-decision{border:1px solid var(--uam-line-strong);border-radius:var(--uam-r-sm);display:inline-flex;overflow:hidden}.uam-decision button{color:var(--uam-ink-2);font:inherit;background:0 0;border:0;padding:6px 9px;font-size:.77rem}.uam-decision button[aria-checked=true]{background:var(--uam-accent);color:var(--uam-accent-ink)}.uam-removal-count{color:var(--uam-bad)!important}.uam-fix-actions{border-top:1px solid var(--uam-line-strong);background:var(--uam-band);font-variant-numeric:tabular-nums;flex-wrap:wrap;justify-content:space-between;align-items:center;gap:10px;margin:20px -18px -18px;padding:12px 18px;display:flex}.uam-fix-actions>div{flex-wrap:wrap;gap:8px;display:flex}.uam-fix-actions button{border:1px solid var(--uam-line-strong);border-radius:var(--uam-r-sm);background:var(--uam-surface);color:var(--uam-ink);font:inherit;padding:8px 13px}.uam-fix-actions .uam-quiet{background:0 0;border-color:#0000}.uam-fix-actions .uam-primary{border-color:var(--uam-accent);background:var(--uam-accent);color:var(--uam-accent-ink)}.uam-fix-actions button:disabled{border-color:var(--uam-line-strong);background:var(--uam-line-soft);color:var(--uam-ink-3)}.uam-fix-reason{text-overflow:ellipsis;white-space:nowrap;max-width:18rem;overflow:hidden}.uam-delete-confirm{grid-template-columns:minmax(0,1fr) auto;align-items:center;width:100%;gap:16px!important;display:grid!important}.uam-delete-confirm-copy{gap:4px!important;display:grid!important}.uam-delete-confirm-copy p{color:var(--uam-ink-2);margin:0;font-size:.8rem}.uam-delete-confirm-actions{flex-wrap:wrap;justify-content:flex-end;gap:8px;display:flex}.uam-fix-actions .uam-delete-danger{border-color:var(--uam-bad);background:var(--uam-bad);color:var(--uam-surface)}.uam-dialog-backdrop{z-index:10;box-sizing:border-box;background:var(--uam-dialog-backdrop);place-items:start center;padding:32px 18px;display:grid;position:absolute;inset:0;overflow:hidden}.uam-dialog{box-sizing:border-box;border:1px solid var(--uam-line-strong);border-radius:var(--uam-r);background:var(--uam-surface);max-block-size:calc(100% - 64px);inline-size:100%;min-inline-size:0;max-inline-size:760px;box-shadow:var(--uam-dialog-shadow);flex-direction:column;display:flex;overflow:hidden}.uam-dialog-header{border-bottom:1px solid var(--uam-line);flex:none;grid-template-columns:minmax(0,1fr) auto;align-items:start;gap:16px;padding:17px 18px 14px;display:grid}.uam-dialog-header h2{margin:0;font-size:1rem}.uam-dialog-header p{color:var(--uam-ink-2);margin:3px 0 0;font-size:.8rem}.uam-dialog-close{border-radius:var(--uam-r-sm);width:38px;min-height:38px;color:var(--uam-ink-2);font:inherit;cursor:pointer;background:0 0;border:1px solid #0000;justify-content:center;align-items:center;padding:0;font-size:1.3rem;line-height:1;display:inline-flex}.uam-dialog-close:disabled{color:var(--uam-ink-3);cursor:default}.uam-corrections-dialog{flex-direction:column;flex:auto;min-block-size:0;display:flex;overflow:hidden}.uam-corrections-dialog-summary{background:var(--uam-drop-bg);color:var(--uam-ink-2);font-variant-numeric:tabular-nums;flex-wrap:wrap;flex:none;gap:6px 14px;padding:10px 18px;font-size:.78rem;display:flex}.uam-corrections-dialog>p{border-top:1px solid var(--uam-line-soft);color:var(--uam-ink-2);margin:0;padding:10px 18px;font-size:.8rem}.uam-corrections-dialog>p[role=alert]{color:var(--uam-bad)}.uam-corrections-dialog>button{border:1px solid var(--uam-line-strong);border-radius:var(--uam-r-sm);background:var(--uam-surface);color:var(--uam-ink);font:inherit;align-self:flex-start;margin:0 18px 12px;padding:7px 12px}.uam-corrections-list{border-top:1px solid var(--uam-line);flex:auto;min-block-size:0;margin:0;padding:0;list-style:none;overflow-y:auto}.uam-corrections-list>li{border-bottom:1px solid var(--uam-line-soft);grid-template-columns:minmax(0,1fr) auto;align-items:center;gap:2px 11px;min-inline-size:0;padding:9px 16px;display:grid}.uam-corrections-list>li:last-child{border-bottom:0}.uam-corrections-list>li:has(.uam-corrections-hold){background:var(--uam-wait-bg)}.uam-corrections-list label{cursor:pointer;grid-template-columns:18px 74px minmax(0,1fr);align-items:center;gap:11px;min-inline-size:0;display:grid}.uam-corrections-list input{margin:0}.uam-corrections-list label>span{color:var(--uam-ink-3);font-variant-numeric:tabular-nums;font-size:.7rem}.uam-corrections-list label>strong{overflow-wrap:anywhere;min-inline-size:0;font-size:.84rem}.uam-corrections-summary,.uam-corrections-hold{grid-column:1/-1;margin:0 0 0 114px;font-size:.76rem}.uam-corrections-summary{color:var(--uam-ink-2);flex-wrap:wrap;gap:2px 12px;display:flex}.uam-corrections-hold{color:var(--uam-wait);font-weight:600}.uam-corrections-footer{border-top:1px solid var(--uam-line);background:var(--uam-band);flex-wrap:wrap;flex:none;align-items:center;gap:10px;padding:12px 18px;display:flex}.uam-corrections-footer-summary{flex-wrap:wrap;gap:4px 10px;display:flex}.uam-corrections-footer-summary>span{color:var(--uam-ink-2);font-variant-numeric:tabular-nums;font-size:.78rem}.uam-corrections-footer button{border:1px solid var(--uam-line-strong);border-radius:var(--uam-r-sm);background:var(--uam-surface);color:var(--uam-ink);font:inherit;padding:7px 14px;font-weight:600}.uam-corrections-actions{gap:8px;margin-inline-start:auto;display:flex}.uam-corrections-footer button[type=submit]{border-color:var(--uam-accent);background:var(--uam-accent);color:var(--uam-accent-ink)}.uam-corrections-footer button:disabled{border-color:var(--uam-line-strong);background:var(--uam-line-soft);color:var(--uam-ink-3)}@media (max-width:860px){.uam-needs-fix{grid-template-columns:minmax(0,1fr)}.uam-fix-queue{border-right:0;border-bottom:1px solid var(--uam-line-strong)}.uam-fix-queue-scroll{max-block-size:300px}.uam-fix-grid,.uam-candidate,.uam-delete-confirm{grid-template-columns:minmax(0,1fr)}.uam-delete-confirm-actions{justify-content:flex-start}}@media (max-width:600px){.uam-band,.uam-fix-submit{flex-direction:column;align-items:stretch}.uam-band .uam-secondary-action,.uam-fix-submit .uam-primary{inline-size:100%}.uam-detail-lineage{flex-direction:column;align-items:stretch}.uam-detail-lineage .uam-secondary-action{inline-size:100%}.uam-dialog-backdrop{padding:12px}.uam-dialog{max-block-size:calc(100% - 24px)}.uam-corrections-list>li{grid-template-columns:minmax(0,1fr)}.uam-corrections-list label{grid-template-columns:18px minmax(0,1fr)}.uam-corrections-list label>strong{grid-column:2}.uam-corrections-list>li>.uam-badge{justify-self:start;margin-inline-start:29px}.uam-corrections-summary,.uam-corrections-hold{overflow-wrap:anywhere;margin-inline-start:29px}.uam-corrections-footer{flex-direction:column;align-items:stretch}.uam-corrections-actions{margin-inline-start:0}.uam-corrections-footer button{inline-size:100%}.uam-corrections-actions{flex-direction:column}}@media (prefers-reduced-motion:reduce){.uam-needs-fix *,.uam-needs-fix :before,.uam-needs-fix :after{scroll-behavior:auto!important;transition-duration:.01ms!important;animation-duration:.01ms!important}}.uam-dashboard{gap:var(--uam-gap);flex-direction:column;display:flex}.uam-viewbar{flex-wrap:wrap;justify-content:space-between;align-items:center;gap:10px;display:flex}.uam-viewbar h2{margin:0}.uam-primary{font:inherit;cursor:pointer;background:var(--uam-accent);color:var(--uam-accent-ink);border:1px solid var(--uam-accent);border-radius:var(--uam-r-sm);padding:8px 18px;font-size:.86rem;font-weight:600}.uam-primary:disabled{border-color:var(--uam-line-strong);background:var(--uam-line-soft);color:var(--uam-ink-3);cursor:default}.uam-jobopen{font:inherit;cursor:pointer;color:var(--uam-ink);text-align:left;background:0 0;border:0;align-items:center;gap:7px;padding:0;font-weight:600;display:inline-flex}.uam-jobopen:hover{color:var(--uam-accent);text-decoration:underline}.uam-fileglyph{width:14px;height:14px;color:var(--uam-ink-3);flex:none}.uam-submission{flex-direction:column;gap:2px;display:flex}.uam-when{font-variant-numeric:tabular-nums;color:var(--uam-ink-2);white-space:nowrap}.uam-submitter{color:var(--uam-ink-3);font-size:.78rem}.uam-tally-ok{color:var(--uam-ok)}.uam-tally-bad{color:var(--uam-bad)}.uam-refreshing{color:var(--uam-ink-3);font-size:.78rem}:where(button,[href],input,textarea,select,label.uam-browse):focus-visible{outline:2px solid var(--uam-focus);outline-offset:1px;box-shadow:var(--uam-focus-ring);border-radius:var(--uam-r-sm)}", wr = {
	code: "AUTHENTICATION_UNAVAILABLE",
	message: "Authentication is temporarily unavailable."
};
function Tr(e) {
	return e !== null && yr.includes(e);
}
var Er = class extends HTMLElement {
	#e;
	#t;
	#n;
	#r;
	#i = !1;
	#a;
	#o = 0;
	#s = 0;
	#c = 0;
	#l;
	#u = (e) => {
		Sr(this, "uam:bulk-submitted", {
			jobId: e.jobId,
			fileName: e.fileName,
			rowCount: e.counts.total
		});
	};
	#d = (e) => {
		let { total: t, succeeded: n, failed: r } = e.counts;
		typeof t == "number" && typeof n == "number" && typeof r == "number" && Sr(this, "uam:bulk-completed", {
			jobId: e.jobId,
			total: t,
			succeeded: n,
			failed: r
		});
	};
	constructor() {
		super(), this.#e = this.attachShadow({ mode: "open" });
		let e = document.createElement("style");
		e.textContent = Cr, this.#t = document.createElement("div"), this.#e.append(e, this.#t);
	}
	get token() {
		return this.#r;
	}
	set token(e) {
		this.#r = e, this.#i = !1, this.#o += 1;
		let t = this.#_();
		e === void 0 ? this.#a?.clearSession() : this.#a !== void 0 && this.#p(this.#a, e, t), this.#v();
	}
	get apiBase() {
		return this.getAttribute("api-base") ?? "/uam/v1";
	}
	get locale() {
		return this.getAttribute("locale") ?? "en-SG";
	}
	get view() {
		let e = this.getAttribute("view"), t = Tr(e) ? e : br;
		return t === "results" && this.jobId === null ? br : t;
	}
	static get observedAttributes() {
		return [
			"locale",
			"view",
			"job-id"
		];
	}
	get jobId() {
		return this.getAttribute("job-id");
	}
	attributeChangedCallback(e) {
		e === "view" && (this.#s += 1), this.#v();
	}
	connectedCallback() {
		this.#f();
		let e = new yt({
			baseUrl: this.apiBase,
			fetch: globalThis.fetch.bind(globalThis),
			onSessionExpired: () => {
				this.#m(e);
			},
			onUnrecoverableError: (t) => {
				this.#h(e, t);
			}
		});
		this.#a = e, this.#n ??= (0, l.createRoot)(this.#t), this.#v(), this.#r !== void 0 && this.#p(e, this.#r, this.#_());
	}
	#f() {
		if (!Object.prototype.hasOwnProperty.call(this, "token")) return;
		let e = this.token;
		delete this.token, this.token = typeof e == "string" ? e : void 0;
	}
	disconnectedCallback() {
		this.#_(), this.#i = !1;
		let e = this.#a;
		this.#a = void 0, e?.clearSession(), this.#n?.unmount(), this.#n = void 0;
	}
	#p(e, t, n) {
		e.exchangeSession(t).then(() => {
			e === this.#a && n === this.#c && this.#l !== n && (this.#i = !0, this.#v());
		}).catch((t) => {
			if (e === this.#a && n === this.#c && this.#l !== n) {
				if (t instanceof R) {
					t.status !== 401 && this.#g(n, t.envelope.code, t.envelope.message);
					return;
				}
				this.#g(n, wr.code, wr.message);
			}
		});
	}
	#m(e) {
		e === this.#a && (this.#i = !1, this.#l = this.#c, this.#v(), Sr(this, "uam:session-expired", {}));
	}
	#h(e, t) {
		e === this.#a && this.#g(this.#c, t.envelope.code, t.envelope.message);
	}
	#g(e, t, n) {
		this.#l = e, Sr(this, "uam:error", {
			code: t,
			message: n
		});
	}
	#_() {
		return this.#c += 1, this.#c;
	}
	#v() {
		this.#a !== void 0 && this.#n?.render((0, c.createElement)(vr, {
			key: this.#o,
			client: this.#a,
			locale: this.locale,
			view: this.view,
			viewRevision: this.#s,
			jobId: this.jobId,
			hasToken: this.#i,
			onBulkSubmitted: this.#u,
			onBulkCompleted: this.#d
		}));
	}
}, Dr = [
	"dashboard",
	"upload",
	"job-details",
	"audit-history",
	"rules-setting"
], Or = [
	"overview",
	"records",
	"attention",
	"deleted"
], kr = [
	"all",
	"needs-fix",
	"investigate",
	"awaiting-review"
], Ar = [
	"all",
	"pending",
	"sent",
	"resolved",
	"needs-fix",
	"investigate",
	"awaiting-review"
], jr = Object.freeze({ page: "dashboard" }), Mr = Object.freeze({
	"uam:host-token-requested": {
		reasonCode: "string",
		demoAccountId: "string"
	},
	"uam:ready": { page: "string" },
	"uam:navigation-changed": {
		page: "string",
		jobId: "string",
		tab: "string",
		filter: "string",
		pageNumber: "number",
		row: "number"
	},
	"uam:session-expired": { reasonCode: "string" },
	"uam:access-denied": {
		reasonCode: "string",
		page: "string",
		jobId: "string"
	},
	"uam:error": {
		reasonCode: "string",
		retryable: "boolean",
		correlationId: "string"
	},
	"uam:dirty-state-changed": {
		dirty: "boolean",
		reasonCode: "string"
	},
	"uam:busy-state-changed": {
		busy: "boolean",
		reasonCode: "string"
	},
	"uam:bulk-submitted": {
		jobId: "string",
		rowCount: "number"
	},
	"uam:bulk-completed": {
		jobId: "string",
		total: "number",
		succeeded: "number",
		failed: "number"
	}
});
function Nr(e, t, n) {
	if (!Object.hasOwn(Mr, t)) return;
	let r = Mr[t], i = {};
	for (let [e, t] of Object.entries(n)) Object.hasOwn(r, e) && Pr(t, r[e]) && (i[e] = t);
	e.dispatchEvent(new CustomEvent(t, {
		bubbles: !0,
		composed: !0,
		detail: Object.freeze(i)
	}));
}
function Pr(e, t) {
	return t === "number" ? typeof e == "number" && Number.isFinite(e) : t !== void 0 && typeof e === t;
}
var Fr = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i, Ir = 1e4, Lr = 1e6;
function Rr(e) {
	return typeof e == "object" && !!e && !Array.isArray(e);
}
function zr(e, t) {
	return typeof t == "string" && e.includes(t);
}
function Br(e, t) {
	return typeof e == "number" && Number.isInteger(e) && e >= 1 && e <= t;
}
function Vr(e) {
	if (!Rr(e) || !zr(Dr, e.page)) return null;
	let t = e.page;
	if (t !== "job-details") return Object.freeze({ page: t });
	let n = Rr(e.params) ? e.params : {};
	if (typeof n.jobId != "string" || !Fr.test(n.jobId)) return null;
	let r = zr(Or, n.tab) ? n.tab : void 0, i = r === "attention" ? kr : r === "records" ? Ar : void 0, a = i !== void 0 && zr(i, n.filter) ? n.filter : void 0, o = {
		jobId: n.jobId,
		...r === void 0 ? {} : { tab: r },
		...a === void 0 ? {} : { filter: a },
		...Br(n.pageNumber, Ir) ? { pageNumber: n.pageNumber } : {},
		...Br(n.row, Lr) ? { row: n.row } : {}
	};
	return Object.freeze({
		page: t,
		params: Object.freeze(o)
	});
}
function Hr(e, t) {
	let n = e.params ?? {}, r = t.params ?? {};
	return e.page === t.page && n.jobId === r.jobId && n.tab === r.tab && n.filter === r.filter && n.pageNumber === r.pageNumber && n.row === r.row;
}
//#endregion
//#region src/app/navigation-reducer.ts
function Ur(e) {
	return {
		target: e,
		dirty: !1,
		busy: !1,
		pendingTarget: null,
		busyNotice: !1
	};
}
function Wr(e, t) {
	switch (t.type) {
		case "navigate": return Hr(e.target, t.target) ? e : e.busy ? e.busyNotice ? e : {
			...e,
			busyNotice: !0
		} : e.dirty && e.target.page !== t.target.page ? e.pendingTarget !== null && Hr(e.pendingTarget, t.target) ? e : {
			...e,
			pendingTarget: t.target
		} : {
			...e,
			target: t.target,
			pendingTarget: null,
			busyNotice: !1
		};
		case "confirm-leave": return e.pendingTarget === null ? e : {
			...e,
			target: e.pendingTarget,
			dirty: !1,
			pendingTarget: null
		};
		case "cancel-leave": return e.pendingTarget === null ? e : {
			...e,
			pendingTarget: null
		};
		case "set-dirty": return e.dirty === t.dirty ? e : {
			...e,
			dirty: t.dirty
		};
		case "set-busy": return e.busy === t.busy ? e : {
			...e,
			busy: t.busy,
			busyNotice: t.busy ? e.busyNotice : !1
		};
		case "dismiss-busy-notice": return e.busyNotice ? {
			...e,
			busyNotice: !1
		} : e;
		case "reset": return Kr(e, t.target) ? e : Ur(t.target);
		case "invalidate": return Ur(e.target);
	}
}
function Gr(e, t) {
	let n = [];
	return Hr(e.target, t.target) || n.push({
		name: "uam:navigation-changed",
		detail: qr(t.target)
	}), e.dirty !== t.dirty && n.push({
		name: "uam:dirty-state-changed",
		detail: t.dirty ? {
			dirty: !0,
			reasonCode: "UPLOAD_FORM_DIRTY"
		} : { dirty: !1 }
	}), e.busy !== t.busy && n.push({
		name: "uam:busy-state-changed",
		detail: t.busy ? {
			busy: !0,
			reasonCode: "UPLOAD_IN_PROGRESS"
		} : { busy: !1 }
	}), n;
}
function Kr(e, t) {
	return Hr(e.target, t) && !e.dirty && !e.busy && e.pendingTarget === null && !e.busyNotice;
}
function qr(e) {
	let t = e.params;
	return {
		page: e.page,
		...t?.jobId === void 0 ? {} : { jobId: t.jobId },
		...t?.tab === void 0 ? {} : { tab: t.tab },
		...t?.filter === void 0 ? {} : { filter: t.filter },
		...t?.pageNumber === void 0 ? {} : { pageNumber: t.pageNumber },
		...t?.row === void 0 ? {} : { row: t.row }
	};
}
//#endregion
//#region src/portal-ui/Button.tsx
function U({ children: e, variant: t = "secondary", size: n = "md", disabled: r = !1, busy: i = !1, type: a = "button", ...o }) {
	return /* @__PURE__ */ (0, H.jsxs)("button", {
		...o,
		type: a,
		className: "p-ui-button",
		"data-variant": t,
		"data-size": n,
		disabled: r || i,
		"aria-busy": i || void 0,
		children: [/* @__PURE__ */ (0, H.jsx)("span", {
			className: "p-ui-button-label",
			"data-busy": i ? "true" : void 0,
			children: e
		}), i ? /* @__PURE__ */ (0, H.jsx)("span", {
			className: "p-ui-button-spinner",
			"aria-hidden": "true"
		}) : null]
	});
}
//#endregion
//#region src/views/auth/ConnectionStateView.tsx
var Jr = {
	unable: "portal.auth.unable.title",
	"origin-not-allowed": "portal.auth.originNotAllowed.title",
	"no-access": "portal.auth.noAccess.title",
	unavailable: "portal.auth.unavailable.title",
	"platform-disabled": "persisted.connection.platformDisabled",
	"identity-not-linked": "persisted.connection.identityNotLinked",
	"user-inactive": "persisted.connection.userInactive"
}, Yr = {
	unable: "portal.auth.unable.description",
	"origin-not-allowed": "portal.auth.originNotAllowed.description",
	"no-access": "portal.auth.noAccess.description",
	unavailable: "portal.auth.unavailable.description",
	"platform-disabled": "persisted.connection.platformDescription",
	"identity-not-linked": "persisted.connection.identityDescription",
	"user-inactive": "persisted.connection.userDescription"
};
function Xr({ authMode: e, issue: t, locale: n, onRetry: r, onReturnToDemoLogin: i }) {
	return /* @__PURE__ */ (0, H.jsx)("section", {
		className: "p-auth-state",
		role: "alert",
		"aria-labelledby": "p-auth-state-title",
		children: /* @__PURE__ */ (0, H.jsxs)("div", {
			className: "p-auth-state-card",
			children: [
				/* @__PURE__ */ (0, H.jsx)("p", {
					className: "p-auth-state-eyebrow",
					children: B(n, "portal.auth.eyebrow")
				}),
				/* @__PURE__ */ (0, H.jsx)("h1", {
					id: "p-auth-state-title",
					className: "p-auth-state-title",
					children: B(n, Jr[t.kind])
				}),
				/* @__PURE__ */ (0, H.jsx)("p", {
					className: "p-auth-state-description",
					children: B(n, Yr[t.kind])
				}),
				t.correlationId === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("p", {
					className: "p-auth-state-reference",
					children: B(n, "portal.auth.reference", { reference: t.correlationId })
				}),
				/* @__PURE__ */ (0, H.jsxs)("div", {
					className: "p-auth-state-actions",
					children: [t.retryable ? /* @__PURE__ */ (0, H.jsx)(U, {
						variant: "primary",
						onClick: r,
						children: B(n, e === "standalone" ? "portal.auth.retry" : "portal.auth.retryConnection")
					}) : null, e === "standalone" ? /* @__PURE__ */ (0, H.jsx)(U, {
						onClick: i,
						children: B(n, "portal.auth.returnToDemoLogin")
					}) : null]
				})
			]
		})
	});
}
//#endregion
//#region src/auth/connection-state.ts
function Zr(e) {
	let t = {
		HOST_TOKEN_INVALID: "unable",
		ORIGIN_NOT_ALLOWED: "origin-not-allowed",
		PLATFORM_DISABLED: "platform-disabled",
		IDENTITY_NOT_LINKED: "identity-not-linked",
		USER_INACTIVE: "user-inactive",
		SERVICE_UNAVAILABLE: "unavailable"
	}, n = e.correlationId ?? "", r = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/iu.test(n) || /^req-[a-z0-9]+$/u.test(n);
	return Object.freeze({
		kind: t[e.code],
		reasonCode: e.code,
		retryable: e.retryable,
		...r ? { correlationId: n } : {}
	});
}
var Qr = Object.freeze({
	kind: "unable",
	reasonCode: "SERVICE_UNAVAILABLE",
	retryable: !0
});
function $r(e) {
	if (e instanceof R) {
		let t = e.envelope.traceId === "" ? {} : { correlationId: e.envelope.traceId };
		switch (e.envelope.code) {
			case "HOST_TOKEN_INVALID": return {
				kind: "unable",
				reasonCode: "HOST_TOKEN_INVALID",
				retryable: !0,
				...t
			};
			case "HOST_ORIGIN_MISMATCH":
			case "ORIGIN_NOT_ALLOWED": return {
				kind: "origin-not-allowed",
				reasonCode: "ORIGIN_NOT_ALLOWED",
				retryable: !1,
				...t
			};
			case "INSUFFICIENT_SCOPE": return {
				kind: "no-access",
				reasonCode: "NO_ACCESS_ASSIGNED",
				retryable: !1,
				...t
			};
			default: return {
				kind: "unavailable",
				reasonCode: "SERVICE_UNAVAILABLE",
				retryable: !0,
				...t
			};
		}
	}
	return {
		kind: "unavailable",
		reasonCode: "SERVICE_UNAVAILABLE",
		retryable: !0
	};
}
//#endregion
//#region src/views/auth/AccessStateView.tsx
var ei = {
	denied: "persisted.access.denied",
	"no-access": "persisted.access.noAccess",
	changed: "persisted.access.changed",
	"module-not-connected": "persisted.access.moduleNotConnected"
}, ti = {
	dashboard: "portal.shell.nav.dashboard",
	upload: "portal.shell.nav.upload",
	"audit-history": "portal.shell.nav.auditHistory",
	"rules-setting": "portal.shell.nav.rulesSetting",
	"job-details": "portal.shell.nav.dashboard"
};
function ni({ kind: e, fallback: t, locale: n, onBack: r }) {
	let i = (0, c.useRef)(null);
	return (0, c.useEffect)(() => {
		i.current?.focus();
	}, [e]), /* @__PURE__ */ (0, H.jsx)("section", {
		className: "p-auth-state",
		role: "alert",
		"aria-labelledby": "p-access-state-title",
		children: /* @__PURE__ */ (0, H.jsxs)("div", {
			className: "p-auth-state-card",
			children: [
				/* @__PURE__ */ (0, H.jsx)("h1", {
					ref: i,
					tabIndex: -1,
					id: "p-access-state-title",
					className: "p-auth-state-title",
					children: B(n, ei[e])
				}),
				/* @__PURE__ */ (0, H.jsx)("p", { children: B(n, e === "no-access" ? "persisted.access.assignGroup" : e === "module-not-connected" ? "persisted.access.moduleDescription" : "persisted.access.description") }),
				t === null ? null : /* @__PURE__ */ (0, H.jsx)(U, {
					variant: "primary",
					onClick: () => {
						r(t);
					},
					children: B(n, "persisted.access.back", { page: B(n, ti[t.page]) })
				})
			]
		})
	});
}
//#endregion
//#region src/views/auth/SessionWarningDialog.tsx
function ri({ snapshot: e, locale: t, onContinue: n, onLogout: r, onReauthenticate: i }) {
	let [a, o] = (0, c.useState)(Math.max(0, Math.ceil(e.idleRemainingMs / 6e4))), s = e.context?.sessionIdleExpiresAt;
	return (0, c.useEffect)(() => {
		if (e.phase !== "idle-warning" || s === void 0) return;
		let t, n = () => {
			let e = Math.max(0, Date.parse(s) - Date.now());
			o(Math.ceil(e / 6e4)), e > 0 && (t = globalThis.setTimeout(n, e % 6e4 || 6e4));
		};
		return n(), () => {
			t !== void 0 && globalThis.clearTimeout(t);
		};
	}, [s, e.phase]), e.context === null ? null : e.phase === "absolute-warning" ? /* @__PURE__ */ (0, H.jsxs)("section", {
		className: "p-auth-absolute-warning",
		role: "status",
		"aria-live": "polite",
		children: [/* @__PURE__ */ (0, H.jsx)("p", { children: B(t, "persisted.session.absoluteWarning") }), /* @__PURE__ */ (0, H.jsx)(U, {
			"data-action": "reauthenticate",
			onClick: i,
			children: B(t, "persisted.session.reauthenticate")
		})]
	}) : e.phase === "idle-warning" ? /* @__PURE__ */ (0, H.jsxs)(xn, {
		title: B(t, "persisted.session.idleWarning"),
		onClose: () => {},
		children: [/* @__PURE__ */ (0, H.jsx)("p", {
			"aria-live": "polite",
			children: a === 1 ? B(t, "persisted.session.remainingOne") : B(t, "persisted.session.remaining", { minutes: a })
		}), /* @__PURE__ */ (0, H.jsxs)("div", {
			className: "p-auth-state-actions",
			children: [/* @__PURE__ */ (0, H.jsx)(U, {
				variant: "primary",
				onClick: n,
				children: B(t, "persisted.session.continue")
			}), e.context.identity.authMode === "standalone" ? /* @__PURE__ */ (0, H.jsx)(U, {
				onClick: r,
				children: B(t, "persisted.session.logout")
			}) : null]
		})]
	}) : null;
}
//#endregion
//#region src/portal-ui/Breadcrumb.tsx
function ii({ ariaLabel: e, items: t }) {
	return /* @__PURE__ */ (0, H.jsx)("nav", {
		className: "p-ui-breadcrumb",
		"aria-label": e,
		children: /* @__PURE__ */ (0, H.jsx)("ol", {
			className: "p-ui-breadcrumb-list",
			children: t.map((e, n) => {
				let r = n === t.length - 1;
				return /* @__PURE__ */ (0, H.jsxs)("li", {
					className: "p-ui-breadcrumb-item",
					children: [e.onSelect === void 0 || r ? /* @__PURE__ */ (0, H.jsx)("span", {
						"aria-current": r ? "page" : void 0,
						children: e.label
					}) : /* @__PURE__ */ (0, H.jsx)("button", {
						type: "button",
						className: "p-ui-breadcrumb-link",
						onClick: e.onSelect,
						children: e.label
					}), r ? null : /* @__PURE__ */ (0, H.jsx)("span", {
						className: "p-ui-breadcrumb-separator",
						"aria-hidden": "true",
						children: "/"
					})]
				}, `${e.label}-${String(n)}`);
			})
		})
	});
}
//#endregion
//#region src/portal-ui/Card.tsx
function W({ title: e, actions: t, children: n }) {
	return /* @__PURE__ */ (0, H.jsxs)("section", {
		className: "p-ui-card",
		children: [e === void 0 && t === void 0 ? null : /* @__PURE__ */ (0, H.jsxs)("header", {
			className: "p-ui-card-header",
			children: [e === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("h2", {
				className: "p-ui-card-title",
				children: e
			}), t === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("div", {
				className: "p-ui-card-actions",
				children: t
			})]
		}), /* @__PURE__ */ (0, H.jsx)("div", {
			className: "p-ui-card-body",
			children: n
		})]
	});
}
//#endregion
//#region src/portal-ui/ConfirmDialog.tsx
function ai({ open: e, title: t, description: n, confirmLabel: r, cancelLabel: i, danger: a = !1, busy: o = !1, onConfirm: s, onCancel: c }) {
	return e ? /* @__PURE__ */ (0, H.jsx)(xn, {
		title: t,
		description: n,
		initialFocusSelector: "[data-action='cancel']",
		busy: o,
		onClose: c,
		children: /* @__PURE__ */ (0, H.jsx)("div", {
			className: "p-ui-confirm-dialog",
			children: /* @__PURE__ */ (0, H.jsxs)("div", {
				className: "p-ui-confirm-dialog-actions",
				children: [/* @__PURE__ */ (0, H.jsx)(U, {
					"data-action": "cancel",
					disabled: o,
					onClick: c,
					children: i
				}), /* @__PURE__ */ (0, H.jsx)(U, {
					"data-action": "confirm",
					variant: a ? "danger" : "primary",
					busy: o,
					onClick: s,
					children: r
				})]
			})
		})
	}) : /* @__PURE__ */ (0, H.jsx)(H.Fragment, {});
}
//#endregion
//#region src/portal-ui/DataTable.tsx
var oi = "a, button, input, select, textarea";
function si({ caption: e, columns: t, rows: n, getRowKey: r, getRowAriaLabel: i, onRowSelect: a, selectedRowKey: o, emptyState: s }) {
	function c(e, t) {
		e.key === "Enter" && a !== void 0 && e.target === e.currentTarget && (e.preventDefault(), a(t));
	}
	function l(e, t) {
		let n = e.target instanceof Element ? e.target.closest(oi) : null;
		a !== void 0 && (n === null || !e.currentTarget.contains(n)) && a(t);
	}
	return /* @__PURE__ */ (0, H.jsx)("div", {
		className: "p-ui-table-scroll",
		children: /* @__PURE__ */ (0, H.jsxs)("table", {
			className: "p-ui-table",
			children: [
				/* @__PURE__ */ (0, H.jsx)("caption", {
					className: "p-ui-visually-hidden",
					children: e
				}),
				/* @__PURE__ */ (0, H.jsx)("thead", { children: /* @__PURE__ */ (0, H.jsx)("tr", { children: t.map((e) => /* @__PURE__ */ (0, H.jsx)("th", {
					scope: "col",
					"data-align": e.align ?? "start",
					children: e.label
				}, e.key)) }) }),
				/* @__PURE__ */ (0, H.jsx)("tbody", { children: n.length === 0 ? /* @__PURE__ */ (0, H.jsx)("tr", {
					className: "p-ui-table-empty-row",
					children: /* @__PURE__ */ (0, H.jsx)("td", {
						colSpan: t.length,
						children: s
					})
				}) : n.map((e) => {
					let n = a !== void 0, s = r(e), u = s === o;
					return /* @__PURE__ */ (0, H.jsx)("tr", {
						className: "p-ui-table-row",
						"data-selectable": n ? "true" : void 0,
						"data-selected": u ? "true" : void 0,
						tabIndex: n ? 0 : void 0,
						"aria-label": i?.(e),
						"aria-current": u ? "true" : void 0,
						onClick: n ? (t) => {
							l(t, e);
						} : void 0,
						onKeyDown: n ? (t) => {
							c(t, e);
						} : void 0,
						children: t.map((t) => /* @__PURE__ */ (0, H.jsx)("td", {
							"data-align": t.align ?? "start",
							children: t.render(e)
						}, t.key))
					}, s);
				}) })
			]
		})
	});
}
//#endregion
//#region src/portal-ui/EmptyState.tsx
function ci({ title: e, description: t, icon: n, actionLabel: r, onAction: i }) {
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "p-ui-empty-state",
		children: [
			n === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("div", {
				className: "p-ui-empty-state-icon",
				"aria-hidden": "true",
				children: n
			}),
			/* @__PURE__ */ (0, H.jsx)("h2", {
				className: "p-ui-empty-state-title",
				children: e
			}),
			t === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("p", {
				className: "p-ui-empty-state-description",
				children: t
			}),
			r !== void 0 && i !== void 0 ? /* @__PURE__ */ (0, H.jsx)(U, {
				variant: "primary",
				onClick: i,
				children: r
			}) : null
		]
	});
}
//#endregion
//#region src/portal-ui/ErrorState.tsx
function li({ locale: e, message: t, title: n, onRetry: r }) {
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "p-ui-error-state",
		role: "alert",
		children: [
			n === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("h2", {
				className: "p-ui-error-state-title",
				children: n
			}),
			/* @__PURE__ */ (0, H.jsx)("p", {
				className: "p-ui-error-state-message",
				children: t
			}),
			r === void 0 ? null : /* @__PURE__ */ (0, H.jsx)(U, {
				variant: "secondary",
				"data-action": "retry",
				onClick: r,
				children: B(e, "portal.ui.retry")
			})
		]
	});
}
var ui = new Intl.DateTimeFormat("en-US", {
	timeZone: "Asia/Singapore",
	day: "2-digit",
	month: "short",
	year: "numeric",
	hour: "2-digit",
	minute: "2-digit",
	hourCycle: "h23"
});
function di(e) {
	let t = ui.formatToParts(new Date(e));
	function n(e) {
		let n = t.find((t) => t.type === e);
		if (n === void 0) throw RangeError(`Unable to format ${e}`);
		return n.value;
	}
	return {
		day: n("day"),
		month: n("month"),
		year: n("year"),
		hour: n("hour"),
		minute: n("minute")
	};
}
function fi(e) {
	let t = di(e);
	return `${t.day} ${t.month} ${t.year}, ${t.hour}:${t.minute}`;
}
function pi(e) {
	let t = di(e);
	return `${t.hour}:${t.minute}`;
}
function mi(e, t) {
	let n = Math.floor(Math.max(0, t - Date.parse(e)) / 6e4);
	if (n < 60) return `${String(n)} min`;
	let r = Math.floor(n / 60);
	return r < 24 ? `${String(r)} h` : `${String(Math.floor(r / 24))} d`;
}
//#endregion
//#region src/portal-ui/InlineAlert.tsx
function hi({ tone: e, title: t, children: n, actionLabel: r, onAction: i }) {
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "p-ui-inline-alert",
		"data-tone": e,
		role: e === "warning" || e === "error" ? "alert" : "status",
		children: [/* @__PURE__ */ (0, H.jsxs)("div", {
			className: "p-ui-inline-alert-copy",
			children: [t === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("strong", {
				className: "p-ui-inline-alert-title",
				children: t
			}), /* @__PURE__ */ (0, H.jsx)("div", {
				className: "p-ui-inline-alert-body",
				children: n
			})]
		}), r !== void 0 && i !== void 0 ? /* @__PURE__ */ (0, H.jsx)(U, {
			size: "sm",
			variant: "secondary",
			"data-action": "inline-alert",
			onClick: i,
			children: r
		}) : null]
	});
}
//#endregion
//#region src/portal-ui/job-status.ts
var gi = {
	RECEIVED: {
		label: "Received",
		tone: "neutral"
	},
	VALIDATING: {
		label: "Validating",
		tone: "info"
	},
	READY: {
		label: "Queued for delivery",
		tone: "info"
	},
	PROCESSING: {
		label: "Processing in CMP",
		tone: "info"
	},
	COMPLETED: {
		label: "Completed",
		tone: "success"
	},
	COMPLETED_WITH_ERRORS: {
		label: "Completed with issues",
		tone: "warning"
	},
	FAILED: {
		label: "Failed",
		tone: "danger"
	},
	VALIDATION_FAILED: {
		label: "Validation failed",
		tone: "danger"
	},
	CANCELLED: {
		label: "Cancelled",
		tone: "neutral"
	}
};
function _i(e, t) {
	return e === "PROCESSING" && t?.uploadState === "OPEN" ? {
		label: "Sending to CMP",
		tone: "info"
	} : gi[e];
}
//#endregion
//#region src/portal-ui/KpiCard.tsx
function vi({ label: e, value: t }) {
	return /* @__PURE__ */ (0, H.jsxs)(H.Fragment, { children: [/* @__PURE__ */ (0, H.jsx)("span", {
		className: "p-ui-kpi-label",
		children: e
	}), /* @__PURE__ */ (0, H.jsx)("strong", {
		className: "p-ui-kpi-value",
		children: t === null ? "-" : t
	})] });
}
function yi({ label: e, value: t, tone: n, onSelect: r, selected: i = !1 }) {
	return r === void 0 ? /* @__PURE__ */ (0, H.jsx)("article", {
		className: "p-ui-kpi-card",
		"data-tone": n,
		children: vi({
			label: e,
			value: t
		})
	}) : /* @__PURE__ */ (0, H.jsx)("button", {
		type: "button",
		className: "p-ui-kpi-card",
		"data-tone": n,
		"aria-pressed": i,
		onClick: r,
		children: vi({
			label: e,
			value: t
		})
	});
}
//#endregion
//#region src/portal-ui/LoadingState.tsx
function bi({ label: e }) {
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "p-ui-loading-state",
		"aria-busy": "true",
		"aria-live": "polite",
		children: [/* @__PURE__ */ (0, H.jsx)("span", {
			className: "p-ui-loading-spinner",
			"aria-hidden": "true"
		}), /* @__PURE__ */ (0, H.jsx)("span", { children: e })]
	});
}
//#endregion
//#region src/portal-ui/PageHeader.tsx
function xi({ title: e, subtitle: t, actions: n, meta: r }) {
	return /* @__PURE__ */ (0, H.jsxs)("header", {
		className: "p-ui-page-header",
		children: [
			/* @__PURE__ */ (0, H.jsxs)("div", {
				className: "p-ui-page-header-copy",
				children: [/* @__PURE__ */ (0, H.jsx)("h1", {
					className: "p-ui-page-title",
					children: e
				}), t === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("p", {
					className: "p-ui-page-subtitle",
					children: t
				})]
			}),
			n === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("div", {
				className: "p-ui-page-actions",
				children: n
			}),
			r === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("div", {
				className: "p-ui-page-meta",
				children: r
			})
		]
	});
}
//#endregion
//#region src/portal-ui/Pagination.tsx
var Si = 10;
function Ci(e, t) {
	let n = Math.max(1, Math.min(e - 2, t - 4)), r = Math.min(t, n + 4);
	return Array.from({ length: r - n + 1 }, (e, t) => n + t);
}
function wi({ locale: e, page: t, total: n, hasNext: r = !1, onPageChange: i }) {
	if (n === 0) return null;
	let a = n === null ? null : Math.max(1, Math.ceil(n / Si)), o = t > 1, s = a === null ? r : t < a;
	function c(e) {
		e.key === "ArrowLeft" && o ? (e.preventDefault(), i(t - 1)) : e.key === "ArrowRight" && s && (e.preventDefault(), i(t + 1));
	}
	return /* @__PURE__ */ (0, H.jsxs)("nav", {
		className: "p-ui-pagination",
		"aria-label": B(e, "portal.ui.pagination.label"),
		onKeyDown: c,
		children: [n === null ? null : /* @__PURE__ */ (0, H.jsx)("span", {
			className: "p-ui-pagination-range",
			children: B(e, "portal.ui.pagination.range", {
				start: (t - 1) * Si + 1,
				end: Math.min(t * Si, n),
				total: n
			})
		}), /* @__PURE__ */ (0, H.jsxs)("div", {
			className: "p-ui-pagination-controls",
			children: [
				/* @__PURE__ */ (0, H.jsx)(U, {
					size: "sm",
					variant: "ghost",
					"data-action": "previous",
					disabled: !o,
					onClick: () => {
						i(t - 1);
					},
					children: B(e, "portal.ui.pagination.previous")
				}),
				a === null ? null : Ci(t, a).map((e) => /* @__PURE__ */ (0, H.jsx)("button", {
					type: "button",
					className: "p-ui-pagination-page",
					"data-page": e,
					"aria-current": e === t ? "page" : void 0,
					onClick: () => {
						i(e);
					},
					children: e
				}, e)),
				/* @__PURE__ */ (0, H.jsx)(U, {
					size: "sm",
					variant: "ghost",
					"data-action": "next",
					disabled: !s,
					onClick: () => {
						i(t + 1);
					},
					children: B(e, "portal.ui.pagination.next")
				})
			]
		})]
	});
}
//#endregion
//#region src/portal-ui/record-state.ts
var Ti = {
	PENDING: {
		label: "Pending",
		tone: "neutral"
	},
	SENT: {
		label: "Sent",
		tone: "info"
	},
	RESOLVED: {
		label: "Resolved",
		tone: "success"
	},
	NEEDS_FIX: {
		label: "Needs Fix",
		tone: "danger"
	},
	AWAITING_REVIEW: {
		label: "Awaiting Review",
		tone: "warning"
	},
	INVESTIGATE: {
		label: "Investigate",
		tone: "warning"
	},
	DISMISSED: {
		label: "Dismissed",
		tone: "neutral"
	}
}, Ei = {
	label: "Unknown",
	tone: "neutral"
};
function Di(e) {
	return e === "UNKNOWN" ? Ei : Ti[e];
}
//#endregion
//#region src/portal-ui/SearchField.tsx
function Oi({ id: e, label: t, description: n, error: r, ...i }) {
	let a = (0, c.useId)(), o = e ?? a, s = n === void 0 ? void 0 : `${o}-description`, l = r === void 0 ? void 0 : `${o}-error`, u = [s, l].filter((e) => e !== void 0).join(" ") || void 0;
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "p-ui-field p-ui-search-field",
		children: [
			/* @__PURE__ */ (0, H.jsx)("label", {
				className: "p-ui-field-label",
				htmlFor: o,
				children: t
			}),
			n === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("span", {
				id: s,
				className: "p-ui-field-description",
				children: n
			}),
			/* @__PURE__ */ (0, H.jsx)("input", {
				...i,
				id: o,
				className: "p-ui-input p-ui-search-input",
				type: "search",
				"aria-invalid": r !== void 0 || void 0,
				"aria-describedby": u
			}),
			r === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("span", {
				id: l,
				className: "p-ui-field-error",
				children: r
			})
		]
	});
}
//#endregion
//#region src/portal-ui/SegmentedControl.tsx
function ki({ ariaLabel: e, options: t, value: n, onChange: r }) {
	let i = (0, c.useRef)([]);
	function a(e, n) {
		let a = null;
		e.key === "ArrowRight" || e.key === "ArrowDown" ? a = (n + 1) % t.length : e.key === "ArrowLeft" || e.key === "ArrowUp" ? a = (n - 1 + t.length) % t.length : e.key === "Home" ? a = 0 : e.key === "End" && (a = t.length - 1);
		let o = a === null ? void 0 : t[a];
		a !== null && o !== void 0 && (e.preventDefault(), r(o.value), i.current[a]?.focus());
	}
	return /* @__PURE__ */ (0, H.jsx)("div", {
		className: "p-ui-segmented",
		role: "radiogroup",
		"aria-label": e,
		children: t.map((e, t) => {
			let o = e.value === n;
			return /* @__PURE__ */ (0, H.jsxs)("button", {
				ref: (e) => {
					i.current[t] = e;
				},
				type: "button",
				className: "p-ui-segmented-option",
				role: "radio",
				"aria-checked": o,
				tabIndex: o ? 0 : -1,
				onClick: () => {
					r(e.value);
				},
				onKeyDown: (e) => {
					a(e, t);
				},
				children: [/* @__PURE__ */ (0, H.jsx)("span", { children: e.label }), e.count === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("span", {
					className: "p-ui-segmented-count",
					children: e.count === null ? "-" : e.count
				})]
			}, e.value);
		})
	});
}
//#endregion
//#region src/portal-ui/SelectField.tsx
function Ai({ id: e, label: t, description: n, error: r, children: i, ...a }) {
	let o = (0, c.useId)(), s = e ?? o, l = n === void 0 ? void 0 : `${s}-description`, u = r === void 0 ? void 0 : `${s}-error`, d = [l, u].filter((e) => e !== void 0).join(" ") || void 0;
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "p-ui-field",
		children: [
			/* @__PURE__ */ (0, H.jsx)("label", {
				className: "p-ui-field-label",
				htmlFor: s,
				children: t
			}),
			n === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("span", {
				id: l,
				className: "p-ui-field-description",
				children: n
			}),
			/* @__PURE__ */ (0, H.jsx)("select", {
				...a,
				id: s,
				className: "p-ui-select",
				"aria-invalid": r !== void 0 || void 0,
				"aria-describedby": d,
				children: i
			}),
			r === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("span", {
				id: u,
				className: "p-ui-field-error",
				children: r
			})
		]
	});
}
//#endregion
//#region src/portal-ui/StatusPill.tsx
function G({ tone: e, children: t }) {
	return /* @__PURE__ */ (0, H.jsx)("span", {
		className: "p-ui-status-pill",
		"data-tone": e,
		children: t
	});
}
//#endregion
//#region src/portal-ui/Tabs.tsx
function ji({ ariaLabel: e, items: t, value: n, onChange: r }) {
	let i = (0, c.useRef)([]);
	function a(e) {
		let n = t[e];
		n !== void 0 && (r(n.value), i.current[e]?.focus());
	}
	function o(e, n) {
		let r = null;
		e.key === "ArrowRight" ? r = (n + 1) % t.length : e.key === "ArrowLeft" ? r = (n - 1 + t.length) % t.length : e.key === "Home" ? r = 0 : e.key === "End" && (r = t.length - 1), r !== null && t.length > 0 && (e.preventDefault(), a(r));
	}
	return /* @__PURE__ */ (0, H.jsx)("div", {
		className: "p-ui-tabs",
		role: "tablist",
		"aria-label": e,
		children: t.map((e, t) => {
			let a = e.value === n;
			return /* @__PURE__ */ (0, H.jsxs)("button", {
				ref: (e) => {
					i.current[t] = e;
				},
				type: "button",
				className: "p-ui-tabs-tab",
				role: "tab",
				"aria-selected": a,
				"aria-controls": e.panelId,
				tabIndex: a ? 0 : -1,
				onClick: () => {
					r(e.value);
				},
				onKeyDown: (e) => {
					o(e, t);
				},
				children: [/* @__PURE__ */ (0, H.jsx)("span", {
					className: "p-ui-tabs-label",
					children: e.label
				}), e.count === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("span", {
					className: "p-ui-tabs-count",
					children: e.count === null ? "-" : e.count
				})]
			}, e.value);
		})
	});
}
//#endregion
//#region src/portal-ui/TextAreaField.tsx
function Mi({ id: e, label: t, description: n, error: r, value: i, maxLength: a, ...o }) {
	let s = (0, c.useId)(), l = e ?? s, u = n === void 0 ? void 0 : `${l}-description`, d = r === void 0 ? void 0 : `${l}-error`, f = a === void 0 ? void 0 : `${l}-count`, p = [
		u,
		d,
		f
	].filter((e) => e !== void 0).join(" ") || void 0;
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "p-ui-field",
		children: [
			/* @__PURE__ */ (0, H.jsx)("label", {
				className: "p-ui-field-label",
				htmlFor: l,
				children: t
			}),
			n === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("span", {
				id: u,
				className: "p-ui-field-description",
				children: n
			}),
			/* @__PURE__ */ (0, H.jsx)("textarea", {
				...o,
				id: l,
				className: "p-ui-textarea",
				value: i,
				maxLength: a,
				"aria-invalid": r !== void 0 || void 0,
				"aria-describedby": p
			}),
			/* @__PURE__ */ (0, H.jsxs)("div", {
				className: "p-ui-field-footer",
				children: [r === void 0 ? /* @__PURE__ */ (0, H.jsx)("span", {}) : /* @__PURE__ */ (0, H.jsx)("span", {
					id: d,
					className: "p-ui-field-error",
					children: r
				}), a === void 0 ? null : /* @__PURE__ */ (0, H.jsxs)("span", {
					id: f,
					className: "p-ui-field-count",
					children: [
						i.length,
						" / ",
						a
					]
				})]
			})
		]
	});
}
//#endregion
//#region src/portal-ui/TextField.tsx
function Ni({ id: e, label: t, description: n, error: r, type: i = "text", ...a }) {
	let o = (0, c.useId)(), s = e ?? o, l = n === void 0 ? void 0 : `${s}-description`, u = r === void 0 ? void 0 : `${s}-error`, d = [l, u].filter((e) => e !== void 0).join(" ") || void 0;
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "p-ui-field",
		children: [
			/* @__PURE__ */ (0, H.jsx)("label", {
				className: "p-ui-field-label",
				htmlFor: s,
				children: t
			}),
			n === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("span", {
				id: l,
				className: "p-ui-field-description",
				children: n
			}),
			/* @__PURE__ */ (0, H.jsx)("input", {
				...a,
				id: s,
				className: "p-ui-input",
				type: i,
				"aria-invalid": r !== void 0 || void 0,
				"aria-describedby": d
			}),
			r === void 0 ? null : /* @__PURE__ */ (0, H.jsx)("span", {
				id: u,
				className: "p-ui-field-error",
				children: r
			})
		]
	});
}
//#endregion
//#region src/views/auth/DemoLoginView.tsx
function Pi(e) {
	let { locale: t, accounts: n, signingInAccountId: r, notice: i, onSelect: a } = e, o = r !== null;
	return /* @__PURE__ */ (0, H.jsx)("section", {
		className: "p-login-page",
		"aria-labelledby": "p-login-title",
		children: /* @__PURE__ */ (0, H.jsxs)("div", {
			className: "p-login-panel",
			children: [
				/* @__PURE__ */ (0, H.jsxs)("header", {
					className: "p-login-header",
					children: [
						/* @__PURE__ */ (0, H.jsx)("p", {
							className: "p-login-eyebrow",
							children: B(t, "portal.login.subtitle")
						}),
						/* @__PURE__ */ (0, H.jsx)("h1", {
							id: "p-login-title",
							className: "p-login-title",
							children: B(t, "portal.login.title")
						}),
						/* @__PURE__ */ (0, H.jsx)("p", {
							className: "p-login-description",
							children: B(t, "portal.login.description")
						})
					]
				}),
				i === "session-ended" ? /* @__PURE__ */ (0, H.jsx)("div", {
					className: "p-login-notice",
					children: /* @__PURE__ */ (0, H.jsx)(hi, {
						tone: "info",
						children: B(t, "portal.login.notice.sessionEnded")
					})
				}) : null,
				n === null ? /* @__PURE__ */ (0, H.jsx)("div", {
					className: "p-login-state",
					children: /* @__PURE__ */ (0, H.jsx)(bi, { label: B(t, "portal.login.loading") })
				}) : n.length === 0 ? /* @__PURE__ */ (0, H.jsx)("div", {
					className: "p-login-state",
					children: /* @__PURE__ */ (0, H.jsx)(ci, { title: B(t, "portal.login.empty") })
				}) : /* @__PURE__ */ (0, H.jsx)("ul", {
					className: "p-login-account-list",
					"aria-label": B(t, "portal.login.accountsLabel"),
					children: n.map((e) => {
						let n = e.id === r;
						return /* @__PURE__ */ (0, H.jsx)("li", {
							className: "p-login-account-item",
							children: /* @__PURE__ */ (0, H.jsxs)("button", {
								type: "button",
								className: "p-login-account-card",
								disabled: o,
								"aria-busy": n ? !0 : void 0,
								onClick: () => {
									a(e.id);
								},
								children: [/* @__PURE__ */ (0, H.jsxs)("span", {
									className: "p-login-account-copy",
									children: [/* @__PURE__ */ (0, H.jsx)("span", {
										className: "p-login-account-label",
										children: e.label
									}), /* @__PURE__ */ (0, H.jsx)("span", {
										className: "p-login-account-description",
										children: e.description
									})]
								}), /* @__PURE__ */ (0, H.jsx)("span", {
									className: "p-login-account-action",
									"aria-hidden": !n || void 0,
									children: n ? B(t, "portal.login.signingIn") : "→"
								})]
							})
						}, e.id);
					})
				})
			]
		})
	});
}
//#endregion
//#region src/views/audit-history/error-message.ts
function Fi(e) {
	return e === void 0 ? {} : Object.fromEntries(Object.entries(e).map(([e, t]) => [e, typeof t == "string" || typeof t == "number" ? t : void 0]));
}
function Ii(e, t) {
	return t instanceof R ? Yt(e, {
		code: t.envelope.code,
		message: t.envelope.message,
		params: Fi(t.envelope.params)
	}) : B(e, "portal.audit.error.message");
}
function Li({ client: e, filters: t, page: n }) {
	let [r, i] = (0, c.useState)(null), [a, o] = (0, c.useState)(null), [s, l] = (0, c.useState)(!0), [u, d] = (0, c.useState)(0), f = (0, c.useRef)(0), p = (0, c.useCallback)(() => {
		d((e) => e + 1);
	}, []);
	return (0, c.useEffect)(() => {
		let r = f.current + 1;
		f.current = r, l(!0), o(null);
		let a = {
			...t.category === void 0 ? {} : { category: t.category },
			...t.outcome === void 0 ? {} : { outcome: t.outcome },
			page: n,
			pageSize: 10
		};
		return e.listAuditEvents(a).then((e) => {
			f.current === r && (i(e), l(!1));
		}).catch((e) => {
			f.current === r && (i(null), o(e), l(!1));
		}), () => {
			f.current === r && (f.current += 1);
		};
	}, [
		e,
		t.category,
		t.outcome,
		n,
		u
	]), {
		data: r,
		error: a,
		loading: s,
		retry: p
	};
}
//#endregion
//#region src/views/audit-history/AuditHistoryPage.tsx
var Ri = ["JOB", "DATA_CHANGE"], zi = [
	"SUCCEEDED",
	"FAILED",
	"CANCELLED"
];
function Bi(e, t) {
	return B(e, `portal.audit.event.${t.eventType}`);
}
function Vi(e, t) {
	return t.actorId === "UAM" ? B(e, "portal.audit.actor.system") : t.actorId;
}
function Hi(e, t) {
	return /* @__PURE__ */ (0, H.jsx)(G, {
		tone: t === "INFO" ? "info" : "warning",
		children: B(e, `portal.audit.severity.${t}`)
	});
}
function K(e) {
	switch (e) {
		case "SUCCEEDED": return "success";
		case "FAILED": return "danger";
		case "CANCELLED": return "neutral";
	}
}
function q(e, t) {
	return /* @__PURE__ */ (0, H.jsx)(G, {
		tone: K(t),
		children: B(e, `portal.audit.outcome.${t}`)
	});
}
function Ui(e, t) {
	return t.rowNumber === null ? B(e, "portal.audit.table.jobRef", { jobId: t.jobId }) : B(e, "portal.audit.table.jobRowRef", {
		jobId: t.jobId,
		row: t.rowNumber
	});
}
function Wi(e, t) {
	return sr.includes(t) ? B(e, `upload.sourceSystem.option.${t}`) : t;
}
function J({ label: e, children: t }) {
	return /* @__PURE__ */ (0, H.jsxs)(H.Fragment, { children: [/* @__PURE__ */ (0, H.jsx)("dt", { children: e }), /* @__PURE__ */ (0, H.jsx)("dd", { children: t })] });
}
function Gi({ event: e, locale: t, navigate: n }) {
	if (e === null) return /* @__PURE__ */ (0, H.jsx)(W, { children: B(t, "portal.audit.detail.none") });
	let r = e.jobStatus === null ? null : _i(e.jobStatus), i = e.recordStateBefore === null ? null : Di(e.recordStateBefore), a = e.recordStateAfter === null ? null : Di(e.recordStateAfter), o = e.correctedFromJobId;
	return /* @__PURE__ */ (0, H.jsx)(W, {
		title: Bi(t, e),
		children: /* @__PURE__ */ (0, H.jsxs)("dl", {
			className: "p-audit-detail-list",
			children: [
				/* @__PURE__ */ (0, H.jsx)(J, {
					label: B(t, "portal.audit.detail.eventId"),
					children: e.eventId
				}),
				/* @__PURE__ */ (0, H.jsx)(J, {
					label: B(t, "portal.audit.detail.category"),
					children: B(t, `portal.audit.category.${e.category}`)
				}),
				/* @__PURE__ */ (0, H.jsx)(J, {
					label: B(t, "portal.audit.detail.severity"),
					children: Hi(t, e.severity)
				}),
				/* @__PURE__ */ (0, H.jsx)(J, {
					label: B(t, "portal.audit.detail.outcome"),
					children: q(t, e.outcome)
				}),
				/* @__PURE__ */ (0, H.jsx)(J, {
					label: B(t, "portal.audit.detail.occurredAt"),
					children: fi(e.occurredAt)
				}),
				/* @__PURE__ */ (0, H.jsx)(J, {
					label: B(t, "portal.audit.detail.actor"),
					children: Vi(t, e)
				}),
				/* @__PURE__ */ (0, H.jsx)(J, {
					label: B(t, "portal.audit.detail.job"),
					children: /* @__PURE__ */ (0, H.jsx)(U, {
						variant: "ghost",
						size: "sm",
						onClick: () => {
							n({
								page: "job-details",
								params: {
									jobId: e.jobId,
									tab: "overview"
								}
							});
						},
						children: e.jobId
					})
				}),
				o === null ? null : /* @__PURE__ */ (0, H.jsx)(J, {
					label: B(t, "portal.audit.detail.correctsJob"),
					children: /* @__PURE__ */ (0, H.jsx)(U, {
						variant: "ghost",
						size: "sm",
						onClick: () => {
							n({
								page: "job-details",
								params: {
									jobId: o,
									tab: "overview"
								}
							});
						},
						children: o
					})
				}),
				e.rowNumber === null ? null : /* @__PURE__ */ (0, H.jsx)(J, {
					label: B(t, "portal.audit.detail.row"),
					children: e.rowNumber
				}),
				r === null ? null : /* @__PURE__ */ (0, H.jsx)(J, {
					label: B(t, "portal.audit.detail.jobStatus"),
					children: /* @__PURE__ */ (0, H.jsx)(G, {
						tone: r.tone,
						children: r.label
					})
				}),
				e.recordCount === null ? null : /* @__PURE__ */ (0, H.jsx)(J, {
					label: B(t, "portal.audit.detail.recordCount"),
					children: e.recordCount
				}),
				e.originatingSystem === null ? null : /* @__PURE__ */ (0, H.jsx)(J, {
					label: B(t, "portal.audit.detail.originatingSystem"),
					children: Wi(t, e.originatingSystem)
				}),
				i === null || a === null ? null : /* @__PURE__ */ (0, H.jsx)(J, {
					label: B(t, "portal.audit.detail.recordState"),
					children: /* @__PURE__ */ (0, H.jsxs)("span", {
						className: "p-audit-state-change",
						"aria-label": B(t, "portal.audit.detail.recordStateChange", {
							before: i.label,
							after: a.label
						}),
						children: [
							/* @__PURE__ */ (0, H.jsx)(G, {
								tone: i.tone,
								children: i.label
							}),
							/* @__PURE__ */ (0, H.jsx)("span", {
								"aria-hidden": "true",
								children: "→"
							}),
							/* @__PURE__ */ (0, H.jsx)(G, {
								tone: a.tone,
								children: a.label
							})
						]
					})
				})
			]
		})
	});
}
function Ki({ client: e, locale: t, navigate: n }) {
	let [r, i] = (0, c.useState)(""), [a, o] = (0, c.useState)(""), [s, l] = (0, c.useState)({}), [u, d] = (0, c.useState)(1), f = Li({
		client: e,
		filters: s,
		page: u
	}), [p, m] = (0, c.useState)(null), h = s.category !== void 0 || s.outcome !== void 0;
	function g(e) {
		e.preventDefault(), l({
			...r === "" ? {} : { category: r },
			...a === "" ? {} : { outcome: a }
		}), d(1);
	}
	function _() {
		i(""), o(""), l({}), d(1);
	}
	function v() {
		i(""), l((e) => ({ ...e.outcome === void 0 ? {} : { outcome: e.outcome } })), d(1);
	}
	function y() {
		o(""), l((e) => ({ ...e.category === void 0 ? {} : { category: e.category } })), d(1);
	}
	(0, c.useEffect)(() => {
		f.data !== null && m((e) => f.data?.items.some((t) => t.eventId === e) === !0 ? e : f.data?.items[0]?.eventId ?? null);
	}, [f.data]);
	let b = (0, c.useMemo)(() => f.data?.items.find((e) => e.eventId === p) ?? null, [f.data, p]), x = (0, c.useMemo)(() => [
		{
			key: "timestamp",
			label: B(t, "portal.audit.table.timestamp"),
			render: (e) => fi(e.occurredAt)
		},
		{
			key: "event",
			label: B(t, "portal.audit.table.event"),
			render: (e) => /* @__PURE__ */ (0, H.jsxs)("span", {
				className: "p-audit-event-cell",
				children: [/* @__PURE__ */ (0, H.jsx)("span", { children: Bi(t, e) }), /* @__PURE__ */ (0, H.jsx)("small", { children: Ui(t, e) })]
			})
		},
		{
			key: "actor",
			label: B(t, "portal.audit.table.actor"),
			render: (e) => Vi(t, e)
		},
		{
			key: "severity",
			label: B(t, "portal.audit.table.severity"),
			render: (e) => Hi(t, e.severity)
		},
		{
			key: "outcome",
			label: B(t, "portal.audit.table.outcome"),
			render: (e) => q(t, e.outcome)
		}
	], [t]), S = h ? /* @__PURE__ */ (0, H.jsx)(ci, {
		title: B(t, "portal.audit.filteredEmpty.title"),
		description: B(t, "portal.audit.filteredEmpty.description"),
		actionLabel: B(t, "portal.audit.filters.clearAll"),
		onAction: _
	}) : /* @__PURE__ */ (0, H.jsx)(ci, {
		title: B(t, "portal.audit.empty.title"),
		description: B(t, "portal.audit.empty.description")
	}), C = f.error instanceof R && f.error.status === 403;
	return /* @__PURE__ */ (0, H.jsxs)("section", {
		className: "p-audit-page",
		children: [
			/* @__PURE__ */ (0, H.jsx)(xi, {
				title: B(t, "portal.audit.title"),
				subtitle: B(t, "portal.audit.subtitle")
			}),
			/* @__PURE__ */ (0, H.jsx)(hi, {
				tone: "info",
				title: B(t, "portal.audit.scope.title"),
				children: B(t, "portal.audit.scope.body")
			}),
			/* @__PURE__ */ (0, H.jsxs)("form", {
				className: "p-audit-filters",
				"aria-label": B(t, "portal.audit.filters.label"),
				onSubmit: g,
				children: [
					/* @__PURE__ */ (0, H.jsxs)(Ai, {
						label: B(t, "portal.audit.filters.category"),
						value: r,
						onChange: (e) => {
							i(e.currentTarget.value);
						},
						children: [/* @__PURE__ */ (0, H.jsx)("option", {
							value: "",
							children: B(t, "portal.audit.filters.categoryAll")
						}), Ri.map((e) => /* @__PURE__ */ (0, H.jsx)("option", {
							value: e,
							children: B(t, `portal.audit.category.${e}`)
						}, e))]
					}),
					/* @__PURE__ */ (0, H.jsxs)(Ai, {
						label: B(t, "portal.audit.filters.outcome"),
						value: a,
						onChange: (e) => {
							o(e.currentTarget.value);
						},
						children: [/* @__PURE__ */ (0, H.jsx)("option", {
							value: "",
							children: B(t, "portal.audit.filters.outcomeAll")
						}), zi.map((e) => /* @__PURE__ */ (0, H.jsx)("option", {
							value: e,
							children: B(t, `portal.audit.outcome.${e}`)
						}, e))]
					}),
					/* @__PURE__ */ (0, H.jsxs)("div", {
						className: "p-audit-filter-actions",
						children: [/* @__PURE__ */ (0, H.jsx)(U, {
							type: "submit",
							variant: "primary",
							children: B(t, "portal.audit.filters.apply")
						}), /* @__PURE__ */ (0, H.jsx)(U, {
							variant: "ghost",
							disabled: !h,
							onClick: _,
							children: B(t, "portal.audit.filters.clearAll")
						})]
					})
				]
			}),
			h ? /* @__PURE__ */ (0, H.jsxs)("div", {
				className: "p-audit-filter-chips",
				"aria-live": "polite",
				children: [s.category === void 0 ? null : /* @__PURE__ */ (0, H.jsxs)("span", {
					className: "p-audit-filter-chip",
					children: [B(t, "portal.audit.filters.chip", {
						name: B(t, "portal.audit.filters.category"),
						value: B(t, `portal.audit.category.${s.category}`)
					}), /* @__PURE__ */ (0, H.jsx)("button", {
						type: "button",
						"aria-label": B(t, "portal.audit.filters.removeChip", {
							name: B(t, "portal.audit.filters.category"),
							value: B(t, `portal.audit.category.${s.category}`)
						}),
						onClick: v,
						children: "×"
					})]
				}), s.outcome === void 0 ? null : /* @__PURE__ */ (0, H.jsxs)("span", {
					className: "p-audit-filter-chip",
					children: [B(t, "portal.audit.filters.chip", {
						name: B(t, "portal.audit.filters.outcome"),
						value: B(t, `portal.audit.outcome.${s.outcome}`)
					}), /* @__PURE__ */ (0, H.jsx)("button", {
						type: "button",
						"aria-label": B(t, "portal.audit.filters.removeChip", {
							name: B(t, "portal.audit.filters.outcome"),
							value: B(t, `portal.audit.outcome.${s.outcome}`)
						}),
						onClick: y,
						children: "×"
					})]
				})]
			}) : null,
			f.loading && f.data === null ? /* @__PURE__ */ (0, H.jsx)(bi, { label: B(t, "portal.audit.loading") }) : null,
			f.error === null || f.data !== null ? null : /* @__PURE__ */ (0, H.jsx)(li, {
				locale: t,
				title: B(t, C ? "portal.audit.denied.title" : "portal.audit.error.title"),
				message: C ? B(t, "portal.audit.denied.message") : Ii(t, f.error),
				...C ? {} : { onRetry: f.retry }
			}),
			f.data === null ? null : /* @__PURE__ */ (0, H.jsxs)("div", {
				className: "p-audit-workspace",
				"aria-busy": f.loading ? "true" : void 0,
				children: [/* @__PURE__ */ (0, H.jsxs)("div", {
					className: "p-audit-list",
					children: [/* @__PURE__ */ (0, H.jsx)(si, {
						caption: B(t, "portal.audit.table.caption"),
						columns: x,
						rows: f.data.items,
						getRowKey: (e) => e.eventId,
						getRowAriaLabel: (e) => B(t, "portal.audit.table.rowLabel", {
							event: Bi(t, e),
							time: fi(e.occurredAt)
						}),
						onRowSelect: (e) => {
							m(e.eventId);
						},
						selectedRowKey: p,
						emptyState: S
					}), /* @__PURE__ */ (0, H.jsx)(wi, {
						locale: t,
						page: f.data.page,
						total: f.data.total,
						onPageChange: d
					})]
				}), /* @__PURE__ */ (0, H.jsx)("aside", {
					className: "p-audit-detail",
					children: /* @__PURE__ */ (0, H.jsx)(Gi, {
						event: b,
						locale: t,
						navigate: n
					})
				})]
			})
		]
	});
}
//#endregion
//#region src/views/dashboard/ActiveWork.tsx
var qi = {
	QUEUED: "portal.dashboard.phase.queued",
	VALIDATING: "portal.dashboard.phase.validating",
	READY_TO_PROCESS: "portal.dashboard.phase.ready",
	PROCESSING: "portal.dashboard.phase.processing"
};
function Ji(e) {
	return e === null ? "-" : V(e);
}
function Yi({ locale: e, items: t, total: n, nowMs: r, onShowAll: i, onNavigate: a }) {
	return /* @__PURE__ */ (0, H.jsxs)("article", {
		className: "p-dash-panel",
		"aria-labelledby": "p-dash-active-title",
		children: [/* @__PURE__ */ (0, H.jsxs)("header", {
			className: "p-dash-panel-header",
			children: [/* @__PURE__ */ (0, H.jsxs)("button", {
				type: "button",
				className: "p-dash-panel-heading",
				onClick: i,
				children: [/* @__PURE__ */ (0, H.jsx)("span", {
					id: "p-dash-active-title",
					children: B(e, "portal.dashboard.active.title")
				}), /* @__PURE__ */ (0, H.jsx)("small", { children: B(e, "portal.dashboard.active.subtitle") })]
			}), /* @__PURE__ */ (0, H.jsx)("span", {
				className: "p-dash-panel-count",
				"aria-label": String(n),
				children: V(n)
			})]
		}), t.length === 0 ? /* @__PURE__ */ (0, H.jsx)(ci, { title: B(e, "portal.dashboard.active.empty") }) : /* @__PURE__ */ (0, H.jsx)("ul", {
			className: "p-dash-work-list",
			children: t.map((t) => {
				if (t.phase === null) return null;
				let n = B(e, qi[t.phase]), i = t.progressPercent === null ? null : Math.round(t.progressPercent);
				return /* @__PURE__ */ (0, H.jsxs)("li", {
					className: "p-dash-work-row",
					children: [/* @__PURE__ */ (0, H.jsxs)("div", {
						className: "p-dash-work-copy",
						children: [
							/* @__PURE__ */ (0, H.jsxs)("strong", {
								className: "p-dash-job-line",
								children: [
									/* @__PURE__ */ (0, H.jsx)("span", { children: t.job.jobId }),
									/* @__PURE__ */ (0, H.jsx)("span", {
										"aria-hidden": "true",
										children: " · "
									}),
									/* @__PURE__ */ (0, H.jsx)("span", {
										className: "p-dash-file-name",
										title: t.job.fileName,
										children: t.job.fileName
									})
								]
							}),
							/* @__PURE__ */ (0, H.jsxs)("div", {
								className: "p-dash-work-meta",
								children: [
									/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.dashboard.count.records", { count: Ji(t.job.counts.total) }) }),
									/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.dashboard.createdBy", { name: t.job.submittedBy }) }),
									/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.dashboard.started", {
										time: fi(t.job.submittedAt),
										age: mi(t.job.submittedAt, r)
									}) })
								]
							}),
							/* @__PURE__ */ (0, H.jsxs)("div", {
								className: "p-dash-progress-row",
								children: [/* @__PURE__ */ (0, H.jsx)("progress", {
									className: "p-dash-progress",
									max: 100,
									value: i ?? void 0,
									"aria-label": i === null ? B(e, "portal.dashboard.progressUnavailable") : B(e, "portal.dashboard.progress", { percent: i })
								}), i === null ? null : /* @__PURE__ */ (0, H.jsxs)("span", { children: [String(i), "%"] })]
							})
						]
					}), /* @__PURE__ */ (0, H.jsxs)("div", {
						className: "p-dash-work-actions",
						children: [/* @__PURE__ */ (0, H.jsx)(G, {
							tone: "info",
							children: n
						}), /* @__PURE__ */ (0, H.jsx)(U, {
							size: "sm",
							onClick: () => {
								a({
									page: "job-details",
									params: {
										jobId: t.job.jobId,
										tab: "overview"
									}
								});
							},
							children: B(e, "portal.dashboard.attention.viewJob")
						})]
					})]
				}, t.job.jobId);
			})
		})]
	});
}
//#endregion
//#region src/views/dashboard/AttentionQueue.tsx
var Xi = {
	JOB_FAILED: {
		labelKey: "portal.dashboard.attention.jobFailed",
		actionKey: "portal.dashboard.attention.viewFailure",
		tone: "danger",
		tab: "overview"
	},
	VALIDATION_FAILED: {
		labelKey: "portal.dashboard.attention.validationFailed",
		actionKey: "portal.dashboard.attention.viewValidation",
		tone: "danger",
		tab: "overview"
	},
	INVESTIGATE: {
		labelKey: "portal.dashboard.attention.investigate",
		actionKey: "portal.dashboard.attention.viewJob",
		tone: "warning",
		tab: "attention",
		filter: "investigate"
	},
	NEEDS_FIX: {
		labelKey: "portal.dashboard.attention.needsFix",
		actionKey: "portal.dashboard.attention.fixRecords",
		tone: "warning",
		tab: "attention",
		filter: "needs-fix"
	},
	AWAITING_REVIEW: {
		labelKey: "portal.dashboard.attention.awaitingReview",
		actionKey: "portal.dashboard.attention.viewJob",
		tone: "neutral",
		tab: "attention",
		filter: "awaiting-review"
	}
};
function Zi(e, t) {
	let n = e.job.counts.delivery, r = [
		n.needsFix === null || n.needsFix <= 0 ? null : B(t, "portal.dashboard.count.needsFix", { count: V(n.needsFix) }),
		n.investigate === null || n.investigate <= 0 ? null : B(t, "portal.dashboard.count.investigate", { count: V(n.investigate) }),
		n.awaitingReview === null || n.awaitingReview <= 0 ? null : B(t, "portal.dashboard.count.awaitingReview", { count: V(n.awaitingReview) })
	].filter((e) => e !== null);
	return r.length > 0 ? r.join(" · ") : B(t, "portal.dashboard.count.records", { count: Qi(e.job.counts.total) });
}
function Qi(e) {
	return e === null ? "-" : V(e);
}
function $i(e) {
	let t = e.primaryAttentionReason;
	if (t === null) return {
		page: "job-details",
		params: {
			jobId: e.job.jobId,
			tab: "overview"
		}
	};
	let n = Xi[t];
	return {
		page: "job-details",
		params: {
			jobId: e.job.jobId,
			tab: n.tab,
			...n.filter === void 0 ? {} : { filter: n.filter }
		}
	};
}
function ea({ locale: e, items: t, total: n, nowMs: r, onShowAll: i, onNavigate: a }) {
	return /* @__PURE__ */ (0, H.jsxs)("article", {
		className: "p-dash-panel",
		"aria-labelledby": "p-dash-attention-title",
		children: [/* @__PURE__ */ (0, H.jsxs)("header", {
			className: "p-dash-panel-header",
			children: [/* @__PURE__ */ (0, H.jsxs)("button", {
				type: "button",
				className: "p-dash-panel-heading",
				onClick: i,
				children: [/* @__PURE__ */ (0, H.jsx)("span", {
					id: "p-dash-attention-title",
					children: B(e, "portal.dashboard.attention.title")
				}), /* @__PURE__ */ (0, H.jsx)("small", { children: B(e, "portal.dashboard.attention.subtitle") })]
			}), /* @__PURE__ */ (0, H.jsx)("span", {
				className: "p-dash-panel-count",
				"aria-label": String(n),
				children: V(n)
			})]
		}), t.length === 0 ? /* @__PURE__ */ (0, H.jsx)(ci, { title: B(e, "portal.dashboard.attention.empty") }) : /* @__PURE__ */ (0, H.jsx)("ul", {
			className: "p-dash-work-list",
			children: t.map((t) => {
				let n = t.primaryAttentionReason;
				if (n === null) return null;
				let i = Xi[n];
				return /* @__PURE__ */ (0, H.jsxs)("li", {
					className: "p-dash-work-row",
					children: [/* @__PURE__ */ (0, H.jsxs)("div", {
						className: "p-dash-work-copy",
						children: [/* @__PURE__ */ (0, H.jsxs)("strong", {
							className: "p-dash-job-line",
							children: [
								/* @__PURE__ */ (0, H.jsx)("span", { children: t.job.jobId }),
								/* @__PURE__ */ (0, H.jsx)("span", {
									"aria-hidden": "true",
									children: " · "
								}),
								/* @__PURE__ */ (0, H.jsx)("span", {
									className: "p-dash-file-name",
									title: t.job.fileName,
									children: t.job.fileName
								})
							]
						}), /* @__PURE__ */ (0, H.jsxs)("div", {
							className: "p-dash-work-meta",
							children: [
								/* @__PURE__ */ (0, H.jsx)("span", { children: Zi(t, e) }),
								/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.dashboard.createdBy", { name: t.job.submittedBy }) }),
								/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.dashboard.waiting", { age: mi(t.lastActivityAt, r) }) })
							]
						})]
					}), /* @__PURE__ */ (0, H.jsxs)("div", {
						className: "p-dash-work-actions",
						children: [/* @__PURE__ */ (0, H.jsx)(G, {
							tone: i.tone,
							children: B(e, i.labelKey)
						}), /* @__PURE__ */ (0, H.jsx)(U, {
							size: "sm",
							onClick: () => {
								a($i(t));
							},
							children: B(e, i.actionKey)
						})]
					})]
				}, t.job.jobId);
			})
		})]
	});
}
//#endregion
//#region src/views/dashboard/DashboardHeader.tsx
function ta({ locale: e, lastSuccessAt: t, refreshing: n, onRefresh: r, onUpload: i }) {
	let a = t === null ? B(e, "portal.dashboard.notUpdated") : B(e, "portal.dashboard.lastUpdated", { time: pi(t.toISOString()) });
	return /* @__PURE__ */ (0, H.jsx)(xi, {
		title: B(e, "portal.dashboard.title"),
		subtitle: B(e, "portal.dashboard.subtitle"),
		actions: /* @__PURE__ */ (0, H.jsxs)(H.Fragment, { children: [/* @__PURE__ */ (0, H.jsx)(U, {
			busy: n,
			onClick: r,
			children: B(e, "portal.dashboard.refresh")
		}), /* @__PURE__ */ (0, H.jsx)(U, {
			variant: "primary",
			onClick: i,
			children: B(e, "portal.dashboard.upload")
		})] }),
		meta: /* @__PURE__ */ (0, H.jsxs)("div", {
			className: "p-dash-header-meta",
			children: [/* @__PURE__ */ (0, H.jsx)("span", { children: a }), /* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.dashboard.timezone") })]
		})
	});
}
//#endregion
//#region src/views/dashboard/dashboard-model.ts
var na = [
	"JOB_FAILED",
	"VALIDATION_FAILED",
	"INVESTIGATE",
	"NEEDS_FIX",
	"AWAITING_REVIEW"
], ra = /* @__PURE__ */ new Set([
	"RECEIVED",
	"VALIDATING",
	"READY",
	"PROCESSING"
]), ia = new Intl.DateTimeFormat("en-CA", {
	timeZone: "Asia/Singapore",
	year: "numeric",
	month: "2-digit",
	day: "2-digit"
}), aa = 864e5, oa = 288e5, sa = 10;
function ca(e) {
	return e !== null && e > 0;
}
function la(e) {
	switch (e) {
		case "RECEIVED": return "QUEUED";
		case "VALIDATING": return "VALIDATING";
		case "READY": return "READY_TO_PROCESS";
		case "PROCESSING": return "PROCESSING";
		default: return null;
	}
}
function ua(e) {
	let t = [];
	return e.status === "FAILED" && t.push("JOB_FAILED"), e.status === "VALIDATION_FAILED" && t.push("VALIDATION_FAILED"), ca(e.counts.delivery.investigate) && t.push("INVESTIGATE"), ca(e.counts.delivery.needsFix) && t.push("NEEDS_FIX"), ca(e.counts.delivery.awaitingReview) && t.push("AWAITING_REVIEW"), t;
}
function da(e) {
	return e.counts.pending === null || e.counts.total <= 0 ? null : (e.counts.total - e.counts.pending) / e.counts.total * 100;
}
function fa(e) {
	return e.completedAt ?? e.submittedAt;
}
function pa(e) {
	let t = ua(e);
	return {
		job: e,
		attentionReasons: t,
		primaryAttentionReason: t[0] ?? null,
		phase: la(e.status),
		progressPercent: da(e),
		lastActivityAt: fa(e)
	};
}
function ma(e) {
	let t = Object.fromEntries(ia.formatToParts(e).filter((e) => e.type !== "literal").map((e) => [e.type, Number(e.value)])), n = t.year, r = t.month, i = t.day;
	if (n === void 0 || r === void 0 || i === void 0) throw Error("Unable to calculate the Singapore calendar day.");
	return Date.UTC(n, r - 1, i) - oa;
}
function ha(e, t) {
	if (e === null) return !1;
	let n = ma(t), r = Date.parse(e);
	return r >= n && r < n + aa;
}
function ga(e, t) {
	return e.status === "COMPLETED" && ha(e.completedAt, t);
}
function _a(e, t) {
	return e.status === "FAILED" && ha(e.completedAt, t);
}
function va(e, t) {
	let n = Date.parse(fa(t)) - Date.parse(fa(e));
	return n === 0 ? t.jobId.localeCompare(e.jobId, "en") : n;
}
function ya(e, t) {
	let n = e.map(pa), r = n.filter((e) => e.primaryAttentionReason !== null).sort((e, t) => {
		let n = na.indexOf(e.primaryAttentionReason) - na.indexOf(t.primaryAttentionReason);
		if (n !== 0) return n;
		let r = Date.parse(e.lastActivityAt) - Date.parse(t.lastActivityAt);
		return r === 0 ? t.job.jobId.localeCompare(e.job.jobId, "en") : r;
	}), i = n.filter((e) => e.phase !== null && e.primaryAttentionReason === null).sort((e, t) => va(e.job, t.job));
	return {
		metrics: {
			needsAttention: r.length,
			inProgress: e.filter((e) => ra.has(e.status)).length,
			completedToday: e.filter((e) => ga(e, t)).length,
			failedToday: e.filter((e) => _a(e, t)).length
		},
		attentionTotal: r.length,
		attentionItems: r.slice(0, 3),
		activeTotal: i.length,
		activeItems: i.slice(0, 3)
	};
}
function Y(e, t, n) {
	let r = ma(n) + aa, i = r - (t === "TODAY" ? 1 : t === "LAST_7_DAYS" ? 7 : 30) * aa, a = Date.parse(e.submittedAt);
	return a >= i && a < r;
}
function ba(e, t, n) {
	switch (t) {
		case "ALL": return !0;
		case "IN_PROGRESS": return ra.has(e.status);
		case "NEEDS_ATTENTION": return ua(e).length > 0;
		case "COMPLETED": return e.status === "COMPLETED" || e.status === "COMPLETED_WITH_ERRORS";
		case "COMPLETED_TODAY": return ga(e, n);
		case "FAILED": return e.status === "FAILED" || e.status === "VALIDATION_FAILED";
		case "FAILED_TODAY": return _a(e, n);
		case "CANCELLED": return e.status === "CANCELLED";
	}
}
function xa(e, t, n) {
	let r = t.search.trim().slice(0, 100).toLocaleLowerCase("en-SG"), i = e.filter((e) => r.length === 0 || e.jobId.toLocaleLowerCase("en-SG").includes(r) || e.fileName.toLocaleLowerCase("en-SG").includes(r)).filter((e) => ba(e, t.status, n)).filter((e) => Y(e, t.dateRange, n)).sort(va), a = Math.max(1, Math.floor(t.page)), o = Math.max(1, Math.ceil(i.length / sa)), s = Math.min(a, o), c = (s - 1) * sa;
	return {
		items: i.slice(c, c + sa),
		page: s,
		pageSize: sa,
		total: i.length
	};
}
//#endregion
//#region src/views/dashboard/MetricCards.tsx
function Sa({ locale: e, metrics: t, status: n, onSelect: r }) {
	return /* @__PURE__ */ (0, H.jsxs)("section", {
		className: "p-dash-metrics",
		"aria-label": B(e, "portal.dashboard.metricsLabel"),
		children: [
			/* @__PURE__ */ (0, H.jsx)(yi, {
				label: B(e, "portal.dashboard.metric.needsAttention"),
				value: t.needsAttention,
				tone: "warning",
				selected: n === "NEEDS_ATTENTION",
				onSelect: () => {
					r("NEEDS_ATTENTION");
				}
			}),
			/* @__PURE__ */ (0, H.jsx)(yi, {
				label: B(e, "portal.dashboard.metric.inProgress"),
				value: t.inProgress,
				tone: "info",
				selected: n === "IN_PROGRESS",
				onSelect: () => {
					r("IN_PROGRESS");
				}
			}),
			/* @__PURE__ */ (0, H.jsx)(yi, {
				label: B(e, "portal.dashboard.metric.completedToday"),
				value: t.completedToday,
				tone: "success",
				selected: n === "COMPLETED_TODAY",
				onSelect: () => {
					r("COMPLETED_TODAY");
				}
			}),
			/* @__PURE__ */ (0, H.jsx)(yi, {
				label: B(e, "portal.dashboard.metric.failedToday"),
				value: t.failedToday,
				tone: "danger",
				selected: n === "FAILED_TODAY",
				onSelect: () => {
					r("FAILED_TODAY");
				}
			})
		]
	});
}
//#endregion
//#region src/views/dashboard/RecentJobFilters.tsx
function Ca({ locale: e, search: t, status: n, dateRange: r, onSearchChange: i, onStatusChange: a, onDateRangeChange: o, onClear: s }) {
	function c(e) {
		a(e.target.value);
	}
	function l(e) {
		o(e.target.value);
	}
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "p-dash-filters",
		children: [
			/* @__PURE__ */ (0, H.jsx)(Oi, {
				label: B(e, "portal.dashboard.recent.search"),
				placeholder: B(e, "portal.dashboard.recent.searchPlaceholder"),
				maxLength: 100,
				value: t,
				onChange: (e) => {
					i(e.target.value);
				}
			}),
			/* @__PURE__ */ (0, H.jsxs)(Ai, {
				label: B(e, "portal.dashboard.recent.status"),
				value: n,
				onChange: c,
				children: [
					/* @__PURE__ */ (0, H.jsx)("option", {
						value: "ALL",
						children: B(e, "portal.dashboard.recent.statusAll")
					}),
					/* @__PURE__ */ (0, H.jsx)("option", {
						value: "IN_PROGRESS",
						children: B(e, "portal.dashboard.recent.statusInProgress")
					}),
					/* @__PURE__ */ (0, H.jsx)("option", {
						value: "NEEDS_ATTENTION",
						children: B(e, "portal.dashboard.recent.statusNeedsAttention")
					}),
					/* @__PURE__ */ (0, H.jsx)("option", {
						value: "COMPLETED",
						children: B(e, "portal.dashboard.recent.statusCompleted")
					}),
					/* @__PURE__ */ (0, H.jsx)("option", {
						value: "COMPLETED_TODAY",
						children: B(e, "portal.dashboard.recent.statusCompletedToday")
					}),
					/* @__PURE__ */ (0, H.jsx)("option", {
						value: "FAILED",
						children: B(e, "portal.dashboard.recent.statusFailed")
					}),
					/* @__PURE__ */ (0, H.jsx)("option", {
						value: "FAILED_TODAY",
						children: B(e, "portal.dashboard.recent.statusFailedToday")
					}),
					/* @__PURE__ */ (0, H.jsx)("option", {
						value: "CANCELLED",
						children: B(e, "portal.dashboard.recent.statusCancelled")
					})
				]
			}),
			/* @__PURE__ */ (0, H.jsxs)(Ai, {
				label: B(e, "portal.dashboard.recent.dateRange"),
				value: r,
				onChange: l,
				children: [
					/* @__PURE__ */ (0, H.jsx)("option", {
						value: "TODAY",
						children: B(e, "portal.dashboard.recent.today")
					}),
					/* @__PURE__ */ (0, H.jsx)("option", {
						value: "LAST_7_DAYS",
						children: B(e, "portal.dashboard.recent.last7Days")
					}),
					/* @__PURE__ */ (0, H.jsx)("option", {
						value: "LAST_30_DAYS",
						children: B(e, "portal.dashboard.recent.last30Days")
					})
				]
			}),
			/* @__PURE__ */ (0, H.jsx)("div", {
				className: "p-dash-filter-action",
				children: /* @__PURE__ */ (0, H.jsx)(U, {
					size: "sm",
					variant: "ghost",
					onClick: s,
					children: B(e, "portal.dashboard.recent.clear")
				})
			})
		]
	});
}
//#endregion
//#region src/views/dashboard/RecentJobsTable.tsx
function wa(e) {
	return e === null ? "-" : V(e);
}
function Ta({ locale: e, jobs: t, page: n, total: r, hasJobs: i, onPageChange: a, onClear: o, onOpenJob: s, onUpload: c }) {
	let l = [
		{
			key: "job",
			label: B(e, "portal.dashboard.recent.job"),
			render: (e) => /* @__PURE__ */ (0, H.jsxs)("span", {
				className: "p-dash-table-job",
				children: [/* @__PURE__ */ (0, H.jsx)("strong", { children: e.jobId }), /* @__PURE__ */ (0, H.jsx)("span", {
					className: "p-dash-table-file",
					title: e.fileName,
					children: e.fileName
				})]
			})
		},
		{
			key: "created-by",
			label: B(e, "portal.dashboard.recent.createdBy"),
			render: (e) => e.submittedBy
		},
		{
			key: "records",
			label: B(e, "portal.dashboard.recent.records"),
			render: (e) => wa(e.counts.total),
			align: "end"
		},
		{
			key: "status",
			label: B(e, "portal.dashboard.recent.status"),
			render: (e) => {
				let t = _i(e.status);
				return /* @__PURE__ */ (0, H.jsx)(G, {
					tone: t.tone,
					children: t.label
				});
			}
		},
		{
			key: "updated",
			label: B(e, "portal.dashboard.recent.lastUpdated"),
			render: (e) => fi(e.completedAt ?? e.submittedAt)
		},
		{
			key: "action",
			label: B(e, "portal.dashboard.recent.view"),
			render: (t) => /* @__PURE__ */ (0, H.jsx)(U, {
				size: "sm",
				variant: "ghost",
				onClick: () => {
					s(t);
				},
				children: B(e, "portal.dashboard.recent.view")
			}),
			align: "end"
		}
	], u = i ? /* @__PURE__ */ (0, H.jsx)(ci, {
		title: B(e, "portal.dashboard.recent.noMatches"),
		description: B(e, "portal.dashboard.recent.noMatchesDescription"),
		actionLabel: B(e, "portal.dashboard.recent.clear"),
		onAction: o
	}) : /* @__PURE__ */ (0, H.jsx)(ci, {
		title: B(e, "portal.dashboard.recent.noJobs"),
		description: B(e, "portal.dashboard.recent.noJobsDescription"),
		actionLabel: B(e, "portal.dashboard.upload"),
		onAction: c
	});
	return /* @__PURE__ */ (0, H.jsxs)(H.Fragment, { children: [/* @__PURE__ */ (0, H.jsx)(si, {
		caption: B(e, "portal.dashboard.recent.caption"),
		columns: l,
		rows: t,
		getRowKey: (e) => e.jobId,
		getRowAriaLabel: (t) => B(e, "portal.dashboard.recent.openRow", { jobId: t.jobId }),
		onRowSelect: s,
		emptyState: u
	}), r === 0 ? null : /* @__PURE__ */ (0, H.jsx)(wi, {
		locale: e,
		page: n,
		total: r,
		onPageChange: a
	})] });
}
//#endregion
//#region src/views/dashboard/useDashboardJobs.ts
var Ea = 3e4, Da = 12e4, Oa = 100, ka = 10;
async function Aa(e, t) {
	let n = [], r = Infinity;
	for (let i = 1; i <= ka && n.length < r; i += 1) {
		let a = await e.listBulkJobs({
			page: i,
			pageSize: Oa
		});
		if (t()) return null;
		n.push(...a.items), r = a.total;
	}
	return {
		jobs: n,
		truncated: n.length < r
	};
}
function ja({ client: e }) {
	let [t, n] = (0, c.useState)(null), [r, i] = (0, c.useState)(null), [a, o] = (0, c.useState)(!0), [s, l] = (0, c.useState)(!1), [u, d] = (0, c.useState)(null), f = (0, c.useRef)(() => {}), p = (0, c.useCallback)(() => {
		f.current();
	}, []);
	return (0, c.useEffect)(() => {
		let t, r = new AbortController(), a = !1, s = !1, c = Ea;
		function u() {
			return r.signal.aborted;
		}
		function p() {
			clearTimeout(t), t = void 0;
		}
		function m(e) {
			p(), !(u() || document.hidden) && (t = setTimeout(() => {
				t = void 0, h();
			}, e));
		}
		async function h() {
			if (u() || document.hidden || a) return;
			a = !0, o(!0);
			let t;
			try {
				t = await Aa(e, u);
			} catch (e) {
				if (a = !1, u()) return;
				if (i(e), o(!1), s) s = !1, c = Ea, h();
				else {
					let e = c;
					c = Math.min(c * 2, Da), m(e);
				}
				return;
			}
			a = !1, !(u() || t === null) && (n(t.jobs), l(t.truncated), i(null), o(!1), d(/* @__PURE__ */ new Date()), c = Ea, s ? (s = !1, h()) : m(Ea));
		}
		function g() {
			u() || (p(), c = Ea, !document.hidden && (a ? s = !0 : h()));
		}
		function _() {
			p(), !(document.hidden || u()) && (a ? s = !0 : h());
		}
		return f.current = g, document.hidden || h(), document.addEventListener("visibilitychange", _), () => {
			r.abort(), f.current = () => {}, p(), document.removeEventListener("visibilitychange", _);
		};
	}, [e]), {
		jobs: t,
		error: r,
		loading: a,
		stale: t !== null && r !== null,
		truncated: s,
		lastSuccessAt: u,
		refresh: p
	};
}
//#endregion
//#region src/views/dashboard/DashboardPage.tsx
var Ma = {
	search: "",
	status: "ALL",
	dateRange: "LAST_7_DAYS",
	page: 1
}, Na = 300;
function Pa(e, t) {
	return e instanceof Error && e.message.trim().length > 0 ? e.message : B(t, "portal.dashboard.loadErrorMessage");
}
function Fa({ locale: e }) {
	return /* @__PURE__ */ (0, H.jsxs)("section", {
		className: "p-dash-loading",
		"aria-busy": "true",
		"aria-live": "polite",
		children: [
			/* @__PURE__ */ (0, H.jsx)("span", {
				className: "p-dash-visually-hidden",
				children: B(e, "portal.dashboard.loading")
			}),
			/* @__PURE__ */ (0, H.jsx)("div", {
				className: "p-dash-skeleton p-dash-skeleton-metrics",
				"aria-hidden": "true"
			}),
			/* @__PURE__ */ (0, H.jsx)("div", {
				className: "p-dash-skeleton p-dash-skeleton-panel",
				"aria-hidden": "true"
			}),
			/* @__PURE__ */ (0, H.jsx)("div", {
				className: "p-dash-skeleton p-dash-skeleton-panel",
				"aria-hidden": "true"
			}),
			/* @__PURE__ */ (0, H.jsx)("div", {
				className: "p-dash-skeleton p-dash-skeleton-table",
				"aria-hidden": "true"
			})
		]
	});
}
function Ia({ client: e, locale: t, navigate: n }) {
	let r = ja({ client: e }), [i, a] = (0, c.useState)(Ma), [o, s] = (0, c.useState)(""), l = /* @__PURE__ */ new Date(), u = l.getTime();
	(0, c.useEffect)(() => {
		if (o === i.search) return;
		let e = setTimeout(() => {
			a((e) => ({
				...e,
				search: o,
				page: 1
			}));
		}, Na);
		return () => {
			clearTimeout(e);
		};
	}, [i.search, o]);
	let d = (0, c.useMemo)(() => r.jobs === null ? null : ya(r.jobs, l), [r.jobs, l]), f = (0, c.useMemo)(() => r.jobs === null ? null : xa(r.jobs, i, l), [
		r.jobs,
		i,
		l
	]);
	function p(e) {
		n({
			page: "job-details",
			params: {
				jobId: e.jobId,
				tab: "overview"
			}
		});
	}
	function m(e) {
		a((t) => ({
			...t,
			status: e,
			page: 1
		}));
	}
	function h(e) {
		a((t) => ({
			...t,
			dateRange: e,
			page: 1
		}));
	}
	function g(e) {
		switch (e) {
			case "NEEDS_ATTENTION":
				m("NEEDS_ATTENTION");
				return;
			case "IN_PROGRESS":
				m("IN_PROGRESS");
				return;
			case "COMPLETED_TODAY":
				m("COMPLETED_TODAY");
				return;
			case "FAILED_TODAY": m("FAILED_TODAY");
		}
	}
	function _() {
		s(""), a(Ma);
	}
	let v = /* @__PURE__ */ (0, H.jsx)(ta, {
		locale: t,
		lastSuccessAt: r.lastSuccessAt,
		refreshing: r.loading && r.jobs !== null,
		onRefresh: r.refresh,
		onUpload: () => {
			n({ page: "upload" });
		}
	});
	return r.jobs === null ? /* @__PURE__ */ (0, H.jsxs)("section", {
		className: "p-dash-page",
		children: [v, r.loading ? /* @__PURE__ */ (0, H.jsx)(Fa, { locale: t }) : /* @__PURE__ */ (0, H.jsx)(li, {
			locale: t,
			title: B(t, "portal.dashboard.loadErrorTitle"),
			message: Pa(r.error, t),
			onRetry: r.refresh
		})]
	}) : d === null || f === null ? /* @__PURE__ */ (0, H.jsx)("section", {
		className: "p-dash-page",
		children: v
	}) : /* @__PURE__ */ (0, H.jsxs)("section", {
		className: "p-dash-page",
		children: [
			v,
			r.stale ? /* @__PURE__ */ (0, H.jsx)(hi, {
				tone: "warning",
				title: B(t, "portal.dashboard.staleTitle"),
				actionLabel: B(t, "portal.dashboard.tryAgain"),
				onAction: r.refresh,
				children: r.lastSuccessAt === null ? B(t, "portal.dashboard.loadErrorMessage") : B(t, "portal.dashboard.staleMessage", { time: pi(r.lastSuccessAt.toISOString()) })
			}) : null,
			/* @__PURE__ */ (0, H.jsx)(Sa, {
				locale: t,
				metrics: d.metrics,
				status: i.status,
				onSelect: g
			}),
			/* @__PURE__ */ (0, H.jsxs)("section", {
				className: "p-dash-work-grid",
				"aria-label": B(t, "portal.dashboard.workQueuesLabel"),
				children: [/* @__PURE__ */ (0, H.jsx)(ea, {
					locale: t,
					items: d.attentionItems,
					total: d.attentionTotal,
					nowMs: u,
					onShowAll: () => {
						m("NEEDS_ATTENTION");
					},
					onNavigate: n
				}), /* @__PURE__ */ (0, H.jsx)(Yi, {
					locale: t,
					items: d.activeItems,
					total: d.activeTotal,
					nowMs: u,
					onShowAll: () => {
						m("IN_PROGRESS");
					},
					onNavigate: n
				})]
			}),
			/* @__PURE__ */ (0, H.jsxs)("section", {
				className: "p-dash-recent",
				"aria-labelledby": "p-dash-recent-title",
				children: [/* @__PURE__ */ (0, H.jsxs)("header", {
					className: "p-dash-recent-header",
					children: [/* @__PURE__ */ (0, H.jsx)("h2", {
						id: "p-dash-recent-title",
						children: B(t, "portal.dashboard.recent.title")
					}), /* @__PURE__ */ (0, H.jsx)(Ca, {
						locale: t,
						search: o,
						status: i.status,
						dateRange: i.dateRange,
						onSearchChange: s,
						onStatusChange: m,
						onDateRangeChange: h,
						onClear: _
					})]
				}), /* @__PURE__ */ (0, H.jsx)(Ta, {
					locale: t,
					jobs: f.items,
					page: f.page,
					total: f.total,
					hasJobs: r.jobs.length > 0,
					onPageChange: (e) => {
						a((t) => ({
							...t,
							page: e
						}));
					},
					onClear: _,
					onOpenJob: p,
					onUpload: () => {
						n({ page: "upload" });
					}
				})]
			}),
			/* @__PURE__ */ (0, H.jsxs)("footer", {
				className: "p-dash-footer",
				children: [/* @__PURE__ */ (0, H.jsx)("span", { children: B(t, "portal.dashboard.scope") }), r.truncated ? /* @__PURE__ */ (0, H.jsx)("span", { children: B(t, "portal.dashboard.truncated") }) : null]
			})
		]
	});
}
//#endregion
//#region src/views/job-details/DismissDialog.tsx
function La({ locale: e, open: t, busy: n, onConfirm: r, onCancel: i }) {
	return /* @__PURE__ */ (0, H.jsx)(ai, {
		open: t,
		title: B(e, "portal.jobDetails.dismiss.title"),
		description: B(e, "portal.jobDetails.dismiss.description"),
		confirmLabel: B(e, "portal.jobDetails.dismiss.confirm"),
		cancelLabel: B(e, "portal.jobDetails.dismiss.cancel"),
		danger: !0,
		busy: n,
		onConfirm: r,
		onCancel: i
	});
}
//#endregion
//#region src/views/job-details/error-message.ts
function Ra(e) {
	return e === void 0 ? {} : Object.fromEntries(Object.entries(e).map(([e, t]) => [e, typeof t == "string" || typeof t == "number" ? t : void 0]));
}
function za(e, t, n) {
	return t instanceof R ? Yt(e, {
		code: t.envelope.code,
		message: t.envelope.message,
		params: Ra(t.envelope.params)
	}) : B(e, n);
}
//#endregion
//#region src/views/job-details/JobAttention.tsx
function Ba(e) {
	return {
		rowNumber: e.rowNumber,
		displayName: e.displayName,
		state: e.state,
		reasonSummary: e.reasonSummary,
		supersededByJobId: null
	};
}
function Va(e) {
	switch (e) {
		case "needs-fix": return "NEEDS_FIX";
		case "investigate": return "INVESTIGATE";
		case "awaiting-review": return "AWAITING_REVIEW";
	}
}
function Ha({ client: e, jobId: t, locale: n, filter: r, pageNumber: i, counts: a, onFilter: o, onPage: s, onOpenRecord: l, onDeleted: u, draftRows: d }) {
	let [f, p] = (0, c.useState)(null), [m, h] = (0, c.useState)(null), [g, _] = (0, c.useState)(0), [v, y] = (0, c.useState)(null), [b, x] = (0, c.useState)(!1), [S, C] = (0, c.useState)(null), w = (0, c.useRef)(!1);
	async function T() {
		if (!(v === null || w.current)) {
			w.current = !0, x(!0), C(null);
			try {
				await e.deleteRecord(t, v.rowNumber), y(null), _((e) => e + 1), u();
			} catch (e) {
				C(za(n, e, "portal.jobDetails.dismiss.error"));
			} finally {
				w.current = !1, x(!1);
			}
		}
	}
	(0, c.useEffect)(() => {
		let n = new AbortController();
		return p(null), h(null), e.listNeedsFixRecords(t, {
			...r === "all" ? {} : { state: Va(r) },
			page: i,
			pageSize: 10
		}).then((e) => ({
			...e,
			items: e.items.map(Ba)
		})).then((e) => {
			n.signal.aborted || p(e);
		}, (e) => {
			n.signal.aborted || h(e);
		}), () => {
			n.abort();
		};
	}, [
		e,
		r,
		t,
		i,
		g
	]);
	let E = [
		{
			key: "row",
			label: B(n, "portal.jobDetails.attention.columns.row"),
			render: (e) => `#${String(e.rowNumber)}`
		},
		{
			key: "name",
			label: B(n, "portal.jobDetails.attention.columns.name"),
			render: (e) => e.displayName ?? /* @__PURE__ */ (0, H.jsx)("span", {
				className: "p-job-record-missing",
				children: "-"
			})
		},
		{
			key: "state",
			label: B(n, "portal.jobDetails.attention.columns.state"),
			render: (e) => {
				let t = Di(e.state);
				return /* @__PURE__ */ (0, H.jsxs)("div", {
					className: "p-job-record-state",
					children: [
						/* @__PURE__ */ (0, H.jsx)(G, {
							tone: t.tone,
							children: t.label
						}),
						d.has(e.rowNumber) ? /* @__PURE__ */ (0, H.jsx)("small", { children: B(n, "portal.jobDetails.attention.draftSaved") }) : null,
						e.state === "AWAITING_REVIEW" ? /* @__PURE__ */ (0, H.jsx)("small", { children: B(n, "portal.jobDetails.attention.withCmp") }) : null,
						e.supersededByJobId === null ? null : /* @__PURE__ */ (0, H.jsx)("small", { children: B(n, "portal.jobDetails.records.correctedBy", { jobId: e.supersededByJobId }) })
					]
				});
			}
		},
		{
			key: "reason",
			label: B(n, "portal.jobDetails.attention.columns.reason"),
			render: (e) => e.reasonSummary ?? B(n, "portal.jobDetails.records.noIssue")
		},
		{
			key: "action",
			label: B(n, "portal.jobDetails.attention.columns.action"),
			render: (e) => /* @__PURE__ */ (0, H.jsxs)("div", {
				className: "p-job-record-actions",
				children: [e.state === "NEEDS_FIX" || e.state === "INVESTIGATE" ? /* @__PURE__ */ (0, H.jsx)(U, {
					size: "sm",
					variant: "danger",
					disabled: b,
					"data-action": "dismiss-record",
					onClick: () => {
						C(null), y(e);
					},
					children: B(n, "portal.jobDetails.dismiss.action")
				}) : null, /* @__PURE__ */ (0, H.jsx)(U, {
					size: "sm",
					variant: "ghost",
					"data-action": "view-record",
					onClick: () => {
						l(e.rowNumber);
					},
					children: B(n, "portal.jobDetails.records.view")
				})]
			})
		}
	];
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "p-job-attention",
		children: [
			/* @__PURE__ */ (0, H.jsx)(ki, {
				ariaLabel: B(n, "portal.jobDetails.attention.filtersLabel"),
				value: r,
				onChange: o,
				options: [
					{
						value: "all",
						label: B(n, "portal.jobDetails.attention.filter.all"),
						count: a.all
					},
					{
						value: "needs-fix",
						label: B(n, "portal.jobDetails.attention.filter.needsFix"),
						count: a.needsFix
					},
					{
						value: "investigate",
						label: B(n, "portal.jobDetails.attention.filter.investigate"),
						count: a.investigate
					},
					{
						value: "awaiting-review",
						label: B(n, "portal.jobDetails.attention.filter.awaitingReview"),
						count: a.awaitingReview
					}
				]
			}),
			S === null ? null : /* @__PURE__ */ (0, H.jsx)(hi, {
				tone: "error",
				children: S
			}),
			/* @__PURE__ */ (0, H.jsx)("div", {
				className: "p-job-attention-results",
				"aria-live": "polite",
				children: m === null ? f === null ? /* @__PURE__ */ (0, H.jsx)(bi, { label: B(n, "portal.jobDetails.attention.loading") }) : /* @__PURE__ */ (0, H.jsxs)(H.Fragment, { children: [/* @__PURE__ */ (0, H.jsx)(si, {
					caption: B(n, "portal.jobDetails.attention.caption"),
					columns: E,
					rows: f.items,
					getRowKey: (e) => e.rowNumber,
					getRowAriaLabel: (e) => B(n, "portal.jobDetails.records.rowLabel", { row: e.rowNumber }),
					onRowSelect: (e) => {
						l(e.rowNumber);
					},
					emptyState: /* @__PURE__ */ (0, H.jsx)(ci, { title: B(n, "portal.jobDetails.attention.empty") })
				}), /* @__PURE__ */ (0, H.jsx)(wi, {
					locale: n,
					page: i,
					total: f.total,
					onPageChange: s
				})] }) : /* @__PURE__ */ (0, H.jsx)(li, {
					locale: n,
					message: B(n, "portal.jobDetails.attention.error"),
					onRetry: () => {
						_((e) => e + 1);
					}
				})
			}),
			/* @__PURE__ */ (0, H.jsx)(La, {
				locale: n,
				open: v !== null,
				busy: b,
				onConfirm: () => {
					T();
				},
				onCancel: () => {
					y(null);
				}
			})
		]
	});
}
//#endregion
//#region src/views/job-details/JobDeleted.tsx
function Ua({ client: e, jobId: t, locale: n, onCountChange: r, onRestored: i }) {
	let [a, o] = (0, c.useState)(null), [s, l] = (0, c.useState)(null), [u, d] = (0, c.useState)(null), [f, p] = (0, c.useState)(null), [m, h] = (0, c.useState)(1), [g, _] = (0, c.useState)(0), v = (0, c.useRef)(!1);
	(0, c.useEffect)(() => {
		let n = new AbortController();
		return o(null), l(null), e.listDeletedRecords(t).then((e) => {
			n.signal.aborted || (o(e), r(e.length));
		}, (e) => {
			n.signal.aborted || l(e);
		}), () => {
			n.abort();
		};
	}, [
		e,
		t,
		r,
		g
	]);
	let y = (0, c.useMemo)(() => a?.slice((m - 1) * 10, m * 10) ?? [], [m, a]);
	async function b(a) {
		if (!v.current) {
			v.current = !0, p(a), d(null);
			try {
				await e.restoreRecord(t, a), o((e) => {
					if (e === null) return e;
					let t = e.filter((e) => e.rowNumber !== a);
					return r(t.length), t;
				}), i();
			} catch (e) {
				d(za(n, e, "portal.jobDetails.deleted.restoreError"));
			} finally {
				v.current = !1, p(null);
			}
		}
	}
	let x = [
		{
			key: "row",
			label: B(n, "portal.jobDetails.deleted.columns.row"),
			render: (e) => `#${String(e.rowNumber)}`
		},
		{
			key: "name",
			label: B(n, "portal.jobDetails.deleted.columns.name"),
			render: (e) => e.displayName
		},
		{
			key: "state",
			label: B(n, "portal.jobDetails.deleted.columns.state"),
			render: (e) => {
				let t = Di(e.stateBefore);
				return /* @__PURE__ */ (0, H.jsx)(G, {
					tone: t.tone,
					children: t.label
				});
			}
		},
		{
			key: "reason",
			label: B(n, "portal.jobDetails.deleted.columns.reason"),
			render: (e) => e.reasonDetail
		},
		{
			key: "by",
			label: B(n, "portal.jobDetails.deleted.columns.by"),
			render: (e) => e.deletedBy
		},
		{
			key: "at",
			label: B(n, "portal.jobDetails.deleted.columns.at"),
			render: (e) => B(n, "portal.jobDetails.deleted.dateSgt", { date: fi(e.deletedAt) })
		},
		{
			key: "action",
			label: B(n, "portal.jobDetails.deleted.columns.action"),
			render: (e) => /* @__PURE__ */ (0, H.jsx)(U, {
				size: "sm",
				variant: "ghost",
				"data-action": "restore-record",
				busy: f === e.rowNumber,
				disabled: f !== null && f !== e.rowNumber,
				onClick: () => {
					b(e.rowNumber);
				},
				children: B(n, "portal.jobDetails.deleted.restore")
			})
		}
	];
	return s === null ? a === null ? /* @__PURE__ */ (0, H.jsx)(bi, { label: B(n, "portal.jobDetails.deleted.loading") }) : /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "p-job-deleted",
		children: [
			u === null ? null : /* @__PURE__ */ (0, H.jsx)(hi, {
				tone: "error",
				children: u
			}),
			/* @__PURE__ */ (0, H.jsx)(si, {
				caption: B(n, "portal.jobDetails.deleted.caption"),
				columns: x,
				rows: y,
				getRowKey: (e) => e.rowNumber,
				emptyState: /* @__PURE__ */ (0, H.jsx)(ci, { title: B(n, "portal.jobDetails.deleted.empty") })
			}),
			/* @__PURE__ */ (0, H.jsx)(wi, {
				locale: n,
				page: m,
				total: a.length,
				onPageChange: h
			})
		]
	}) : /* @__PURE__ */ (0, H.jsx)(li, {
		locale: n,
		message: B(n, "portal.jobDetails.deleted.error"),
		onRetry: () => {
			_((e) => e + 1);
		}
	});
}
//#endregion
//#region src/views/job-details/JobHeader.tsx
function Wa({ locale: e, job: t, lastUpdatedAt: n, updatesInterrupted: r, onDashboard: i, onRefresh: a, onUpload: o, onSubmitCorrections: s, submitCount: c, submitDisabled: l, onDownloadReport: u, downloadBusy: d, downloadDisabled: f }) {
	let p = _i(t.status, t.delivery), m = [
		"COMPLETED",
		"COMPLETED_WITH_ERRORS",
		"FAILED",
		"VALIDATION_FAILED",
		"CANCELLED"
	].includes(t.status);
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "p-job-header",
		children: [/* @__PURE__ */ (0, H.jsx)(ii, {
			ariaLabel: B(e, "portal.jobDetails.breadcrumb.label"),
			items: [{
				label: B(e, "portal.jobDetails.breadcrumb.dashboard"),
				onSelect: i
			}, { label: B(e, "portal.jobDetails.breadcrumb.job", { jobId: t.jobId }) }]
		}), /* @__PURE__ */ (0, H.jsxs)("div", {
			className: "p-job-header-surface",
			children: [/* @__PURE__ */ (0, H.jsx)(xi, {
				title: t.fileName,
				subtitle: B(e, "portal.jobDetails.header.jobId", { jobId: t.jobId }),
				actions: /* @__PURE__ */ (0, H.jsxs)(H.Fragment, { children: [
					/* @__PURE__ */ (0, H.jsx)(U, {
						variant: "secondary",
						onClick: a,
						children: B(e, "portal.jobDetails.header.refresh")
					}),
					/* @__PURE__ */ (0, H.jsx)(U, {
						variant: "secondary",
						busy: d,
						disabled: f,
						onClick: u,
						children: B(e, "portal.jobDetails.header.downloadIssues")
					}),
					/* @__PURE__ */ (0, H.jsx)(U, {
						variant: "secondary",
						disabled: l,
						onClick: s,
						children: c === null ? B(e, "portal.jobDetails.header.submitCorrections") : B(e, "portal.jobDetails.header.submitCorrectionsCount", { count: c })
					}),
					/* @__PURE__ */ (0, H.jsx)(U, {
						variant: "primary",
						onClick: o,
						children: B(e, "portal.jobDetails.header.uploadAnother")
					})
				] }),
				meta: /* @__PURE__ */ (0, H.jsxs)("div", {
					className: "p-job-header-meta",
					children: [
						/* @__PURE__ */ (0, H.jsxs)("div", {
							className: "p-job-header-meta-item",
							children: [/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.jobDetails.header.status") }), /* @__PURE__ */ (0, H.jsx)(G, {
								tone: p.tone,
								children: p.label
							})]
						}),
						/* @__PURE__ */ (0, H.jsxs)("div", {
							className: "p-job-header-meta-item",
							children: [/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.jobDetails.header.submitted") }), /* @__PURE__ */ (0, H.jsx)("strong", { children: B(e, "portal.jobDetails.header.dateSgt", { date: fi(t.submittedAt) }) })]
						}),
						/* @__PURE__ */ (0, H.jsxs)("div", {
							className: "p-job-header-meta-item",
							children: [/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.jobDetails.header.submittedByLabel") }), /* @__PURE__ */ (0, H.jsx)("strong", { children: t.submittedBy })]
						}),
						/* @__PURE__ */ (0, H.jsxs)("div", {
							className: "p-job-header-meta-item",
							children: [/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.jobDetails.header.lastUpdatedLabel") }), /* @__PURE__ */ (0, H.jsx)("strong", { children: n === null ? "-" : B(e, "portal.jobDetails.header.dateSgt", { date: fi(new Date(n).toISOString()) }) })]
						}),
						/* @__PURE__ */ (0, H.jsxs)("div", {
							className: "p-job-header-meta-item",
							children: [/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.jobDetails.header.connection") }), /* @__PURE__ */ (0, H.jsx)("strong", {
								className: "p-job-connection",
								"data-interrupted": r ? "true" : void 0,
								children: B(e, r ? "portal.jobDetails.header.updatesInterrupted" : "portal.jobDetails.header.liveUpdates")
							})]
						}),
						/* @__PURE__ */ (0, H.jsxs)("div", {
							className: "p-job-header-meta-item p-job-header-reason",
							children: [/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.jobDetails.header.reason") }), /* @__PURE__ */ (0, H.jsx)("strong", { children: t.reason })]
						})
					]
				})
			}), m ? null : /* @__PURE__ */ (0, H.jsx)(hi, {
				tone: "info",
				children: B(e, "portal.jobDetails.header.processingNotice")
			})]
		})]
	});
}
//#endregion
//#region src/views/job-details/JobLineage.tsx
function Ga({ locale: e, job: t, lineage: n, onOpenJob: r }) {
	return /* @__PURE__ */ (0, H.jsx)(W, {
		title: B(e, "portal.jobDetails.lineage.title"),
		children: /* @__PURE__ */ (0, H.jsxs)("div", {
			className: "p-job-lineage",
			children: [
				t.correctedFromJobId === null ? /* @__PURE__ */ (0, H.jsx)("p", {
					className: "p-job-lineage-empty",
					children: B(e, "portal.jobDetails.lineage.original")
				}) : /* @__PURE__ */ (0, H.jsxs)("div", {
					className: "p-job-lineage-item",
					children: [/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.jobDetails.lineage.source") }), /* @__PURE__ */ (0, H.jsx)(U, {
						variant: "ghost",
						size: "sm",
						onClick: () => {
							r(t.correctedFromJobId ?? "");
						},
						children: B(e, "portal.jobDetails.lineage.job", { jobId: t.correctedFromJobId })
					})]
				}),
				/* @__PURE__ */ (0, H.jsxs)("div", {
					className: "p-job-lineage-item",
					"data-current": "true",
					children: [/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.jobDetails.lineage.currentLabel") }), /* @__PURE__ */ (0, H.jsx)("strong", { children: B(e, "portal.jobDetails.lineage.job", { jobId: t.jobId }) })]
				}),
				n?.correctionJobs.map((t) => {
					let n = _i(t.status);
					return /* @__PURE__ */ (0, H.jsxs)("div", {
						className: "p-job-lineage-item",
						children: [
							/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.jobDetails.lineage.correctedBy") }),
							/* @__PURE__ */ (0, H.jsx)(U, {
								variant: "ghost",
								size: "sm",
								onClick: () => {
									r(t.jobId);
								},
								children: B(e, "portal.jobDetails.lineage.job", { jobId: t.jobId })
							}),
							/* @__PURE__ */ (0, H.jsx)(G, {
								tone: n.tone,
								children: n.label
							})
						]
					}, t.jobId);
				})
			]
		})
	});
}
//#endregion
//#region src/views/job-details/job-overview-model.ts
var Ka = [
	"received",
	"validating",
	"queued-for-delivery",
	"sending-to-cmp",
	"processing-in-cmp",
	"outcome"
];
function qa(e) {
	return e.some((e) => e === null) ? null : e.reduce((e, t) => e + (t ?? 0), 0);
}
function Ja(e) {
	switch (e.status) {
		case "RECEIVED": return {
			current: "received",
			failed: null,
			outcome: null
		};
		case "VALIDATING": return {
			current: "validating",
			failed: null,
			outcome: null
		};
		case "VALIDATION_FAILED": return {
			current: "validating",
			failed: "validating",
			outcome: "failed"
		};
		case "READY": return {
			current: "queued-for-delivery",
			failed: null,
			outcome: null
		};
		case "PROCESSING": return e.delivery?.uploadState === "OPEN" ? {
			current: "sending-to-cmp",
			failed: null,
			outcome: null
		} : {
			current: "processing-in-cmp",
			failed: null,
			outcome: null
		};
		case "COMPLETED": return {
			current: "outcome",
			failed: null,
			outcome: "completed"
		};
		case "COMPLETED_WITH_ERRORS": return {
			current: "outcome",
			failed: null,
			outcome: "completed-with-issues"
		};
		case "FAILED":
		case "CANCELLED": return {
			current: "outcome",
			failed: "outcome",
			outcome: "failed"
		};
	}
}
function Ya(e, t = null) {
	let n = e.counts.delivery, r = Ja(e), i = Ka.indexOf(r.current);
	return {
		cards: {
			totalRecords: e.counts.total,
			resolved: n.resolved,
			needsAttention: qa([
				n.needsFix,
				n.investigate,
				n.awaitingReview
			]),
			inProgress: qa([n.pending, n.sent])
		},
		details: {
			pending: n.pending,
			sent: n.sent,
			resolved: n.resolved,
			needsFix: n.needsFix,
			investigate: n.investigate,
			awaitingReview: n.awaitingReview,
			skipped: e.counts.skipped,
			...t === null ? {} : {
				sentToCorrection: t.recordsSentToCorrection,
				deleted: t.recordsDeleted
			}
		},
		lifecycle: {
			...r,
			steps: Ka.map((e, t) => ({
				id: e,
				state: t < i ? "done" : t > i ? "upcoming" : r.failed === e ? "failed" : "current"
			}))
		}
	};
}
//#endregion
//#region src/views/job-details/JobOverview.tsx
var Xa = [
	["pending", "pending"],
	["sent", "sent"],
	["resolved", "resolved"],
	["needsFix", "needsFix"],
	["investigate", "investigate"],
	["awaitingReview", "awaitingReview"],
	["skipped", "skipped"]
], Za = [["sentToCorrection", "sentToCorrection"], ["deleted", "deleted"]];
function Qa(e, t, n) {
	return t === "outcome" && n !== null ? B(e, `portal.jobDetails.lifecycle.${n}`) : B(e, `portal.jobDetails.lifecycle.${t}`);
}
function $a({ locale: e, job: t, lineage: n, onRecords: r, onAttention: i, onDashboard: a, onOpenJob: o }) {
	let s = Ya(t, n), c = n === null ? Xa : [...Xa, ...Za];
	if (s.lifecycle.failed !== null) {
		let n = t.errors.length === 0 ? [B(e, "portal.jobDetails.failure.fallback")] : t.errors.map((t) => Yt(e, t));
		return /* @__PURE__ */ (0, H.jsx)(W, {
			title: B(e, "portal.jobDetails.failure.title"),
			children: /* @__PURE__ */ (0, H.jsxs)("div", {
				className: "p-job-failure",
				children: [
					/* @__PURE__ */ (0, H.jsx)(hi, {
						tone: "error",
						title: B(e, "portal.jobDetails.failure.stage", { stage: Qa(e, s.lifecycle.failed, s.lifecycle.outcome) }),
						children: /* @__PURE__ */ (0, H.jsx)("ul", {
							className: "p-job-failure-reasons",
							children: n.map((e) => /* @__PURE__ */ (0, H.jsx)("li", { children: e }, e))
						})
					}),
					t.completedAt === null ? null : /* @__PURE__ */ (0, H.jsx)("p", {
						className: "p-job-failure-time",
						children: B(e, "portal.jobDetails.failure.time", { date: fi(t.completedAt) })
					}),
					/* @__PURE__ */ (0, H.jsx)(U, {
						variant: "secondary",
						onClick: a,
						children: B(e, "portal.jobDetails.backDashboard")
					})
				]
			})
		});
	}
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "p-job-overview",
		children: [
			/* @__PURE__ */ (0, H.jsxs)("div", {
				className: "p-job-kpis",
				children: [
					/* @__PURE__ */ (0, H.jsx)(yi, {
						label: B(e, "portal.jobDetails.overview.totalRecords"),
						value: s.cards.totalRecords,
						tone: "neutral",
						onSelect: () => {
							r("all");
						}
					}),
					/* @__PURE__ */ (0, H.jsx)(yi, {
						label: B(e, "portal.jobDetails.overview.resolved"),
						value: s.cards.resolved,
						tone: "success",
						onSelect: () => {
							r("resolved");
						}
					}),
					/* @__PURE__ */ (0, H.jsx)(yi, {
						label: B(e, "portal.jobDetails.overview.needsAttention"),
						value: s.cards.needsAttention,
						tone: "warning",
						onSelect: i
					}),
					/* @__PURE__ */ (0, H.jsx)(yi, {
						label: B(e, "portal.jobDetails.overview.inProgress"),
						value: s.cards.inProgress,
						tone: "info",
						onSelect: () => {
							r("pending");
						}
					})
				]
			}),
			/* @__PURE__ */ (0, H.jsxs)("div", {
				className: "p-job-overview-grid",
				children: [/* @__PURE__ */ (0, H.jsx)(W, {
					title: B(e, "portal.jobDetails.lifecycle.title"),
					children: /* @__PURE__ */ (0, H.jsx)("ol", {
						className: "p-job-lifecycle",
						children: s.lifecycle.steps.map((t) => /* @__PURE__ */ (0, H.jsxs)("li", {
							className: "p-job-lifecycle-step",
							"data-state": t.state,
							"aria-current": t.state === "current" ? "step" : void 0,
							children: [/* @__PURE__ */ (0, H.jsx)("span", { children: Qa(e, t.id, s.lifecycle.outcome) }), /* @__PURE__ */ (0, H.jsx)("small", { children: B(e, `portal.jobDetails.lifecycle.state.${t.state}`) })]
						}, t.id))
					})
				}), /* @__PURE__ */ (0, H.jsx)(W, {
					title: B(e, "portal.jobDetails.breakdown.title"),
					children: /* @__PURE__ */ (0, H.jsx)("dl", {
						className: "p-job-breakdown",
						children: c.map(([t, n]) => /* @__PURE__ */ (0, H.jsxs)("div", {
							className: "p-job-breakdown-row",
							children: [/* @__PURE__ */ (0, H.jsx)("dt", { children: B(e, `portal.jobDetails.breakdown.${n}`) }), /* @__PURE__ */ (0, H.jsx)("dd", {
								className: "p-job-breakdown-value",
								children: s.details[t] === null ? "-" : s.details[t]
							})]
						}, t))
					})
				})]
			}),
			/* @__PURE__ */ (0, H.jsx)(Ga, {
				locale: e,
				job: t,
				lineage: n,
				onOpenJob: o
			})
		]
	});
}
//#endregion
//#region src/views/job-details/record-presentation.ts
function eo(e, t) {
	return t.supersededByJobId === null ? Di(t.recordState) : {
		label: B(e, "portal.jobDetails.records.state.sentToCorrection"),
		tone: "neutral"
	};
}
function to(e, t) {
	return t.outcome === null ? t.recordState === "RESOLVED" && t.supersededByJobId === null ? B(e, "portal.jobDetails.records.outcome.accepted") : null : B(e, `portal.jobDetails.records.outcome.${t.outcome.toLowerCase()}`);
}
//#endregion
//#region src/views/job-details/JobRecords.tsx
var no = [
	"ALL",
	"PENDING",
	"SUCCEEDED",
	"FAILED",
	"SKIPPED"
], ro = /* @__PURE__ */ new Map();
function io(e, t) {
	return t.errorMessage === null ? B(e, "portal.jobDetails.records.noIssue") : t.errorCode === null ? t.errorMessage : Yt(e, {
		code: t.errorCode,
		message: t.errorMessage
	});
}
function ao(e, t) {
	let n = to(e, t);
	return n === null ? /* @__PURE__ */ (0, H.jsx)("span", {
		className: "p-job-record-missing",
		children: "-"
	}) : n;
}
function oo({ locale: e, records: t, idTypeLabels: n = ro, error: r, stateFilter: i, statusFilter: a, pageNumber: o, onStateFilter: s, onStatusFilter: c, onPage: l, onOpenRecord: u, onRetry: d }) {
	let f = [
		{
			key: "row",
			label: B(e, "portal.jobDetails.records.columns.row"),
			render: (e) => `#${String(e.rowNumber)}`
		},
		{
			key: "name",
			label: B(e, "portal.jobDetails.records.columns.name"),
			render: (e) => e.displayName ?? /* @__PURE__ */ (0, H.jsx)("span", {
				className: "p-job-record-missing",
				children: "-"
			})
		},
		{
			key: "id-type",
			label: B(e, "portal.jobDetails.records.columns.idType"),
			render: (e) => e.idType.trim() === "" ? /* @__PURE__ */ (0, H.jsx)("span", {
				className: "p-job-record-missing",
				children: "-"
			}) : n.get(e.idType) ?? e.idType
		},
		{
			key: "state",
			label: B(e, "portal.jobDetails.records.columns.state"),
			render: (t) => {
				let n = eo(e, t);
				return /* @__PURE__ */ (0, H.jsxs)("div", {
					className: "p-job-record-state",
					children: [/* @__PURE__ */ (0, H.jsx)(G, {
						tone: n.tone,
						children: n.label
					}), t.supersededByJobId === null ? null : /* @__PURE__ */ (0, H.jsx)("small", { children: B(e, "portal.jobDetails.records.correctedBy", { jobId: t.supersededByJobId }) })]
				});
			}
		},
		{
			key: "outcome",
			label: B(e, "portal.jobDetails.records.columns.outcome"),
			render: (t) => ao(e, t)
		},
		{
			key: "issue",
			label: B(e, "portal.jobDetails.records.columns.issue"),
			render: (t) => io(e, t)
		},
		{
			key: "action",
			label: B(e, "portal.jobDetails.records.columns.action"),
			render: (t) => /* @__PURE__ */ (0, H.jsx)(U, {
				variant: "ghost",
				size: "sm",
				"data-action": "view-record",
				onClick: () => {
					u(t.rowNumber);
				},
				children: B(e, "portal.jobDetails.records.view")
			})
		}
	], p = r instanceof R ? Yt(e, {
		code: r.envelope.code,
		message: r.envelope.message
	}) : B(e, "portal.jobDetails.records.error");
	return /* @__PURE__ */ (0, H.jsxs)(W, {
		title: B(e, "portal.jobDetails.records.title"),
		children: [/* @__PURE__ */ (0, H.jsxs)("div", {
			className: "p-job-record-filters",
			children: [/* @__PURE__ */ (0, H.jsx)(Ai, {
				id: "p-job-record-state-filter",
				label: B(e, "portal.jobDetails.records.stateFilter"),
				value: i,
				onChange: (e) => {
					s(e.currentTarget.value);
				},
				children: Ar.map((t) => /* @__PURE__ */ (0, H.jsx)("option", {
					value: t,
					children: B(e, `portal.jobDetails.records.state.${t}`)
				}, t))
			}), /* @__PURE__ */ (0, H.jsx)(Ai, {
				id: "p-job-record-status-filter",
				label: B(e, "portal.jobDetails.records.statusFilter"),
				value: a,
				onChange: (e) => {
					c(e.currentTarget.value);
				},
				children: no.map((t) => /* @__PURE__ */ (0, H.jsx)("option", {
					value: t,
					children: B(e, `portal.jobDetails.records.status.${t.toLowerCase()}`)
				}, t))
			})]
		}), t === null ? r === null ? /* @__PURE__ */ (0, H.jsx)(bi, { label: B(e, "portal.jobDetails.records.loading") }) : /* @__PURE__ */ (0, H.jsx)(li, {
			locale: e,
			message: p,
			onRetry: d
		}) : /* @__PURE__ */ (0, H.jsxs)(H.Fragment, { children: [/* @__PURE__ */ (0, H.jsx)(si, {
			caption: B(e, "portal.jobDetails.records.caption"),
			columns: f,
			rows: t.items,
			getRowKey: (e) => e.rowNumber,
			getRowAriaLabel: (t) => B(e, "portal.jobDetails.records.rowLabel", { row: t.rowNumber }),
			onRowSelect: (e) => {
				u(e.rowNumber);
			},
			emptyState: /* @__PURE__ */ (0, H.jsx)(ci, { title: B(e, "portal.jobDetails.records.empty") })
		}), /* @__PURE__ */ (0, H.jsx)(wi, {
			locale: e,
			page: o,
			total: t.total,
			onPageChange: l
		})] })]
	});
}
//#endregion
//#region src/views/job-details/AdditionalChanges.tsx
function so({ locale: e, issueFields: t, fields: n, selectedField: r, state: i, onSelectedField: a, onAdd: o, onChange: s, onRemove: c }) {
	let l = v.filter((e) => !t.includes(e) && !n.includes(e));
	return /* @__PURE__ */ (0, H.jsxs)("section", {
		className: "p-job-detail-section",
		"aria-labelledby": "p-job-additional-title",
		children: [
			/* @__PURE__ */ (0, H.jsx)("h3", {
				id: "p-job-additional-title",
				children: B(e, "portal.jobDetails.detail.additional.title")
			}),
			/* @__PURE__ */ (0, H.jsxs)("div", {
				className: "p-job-detail-add-control",
				children: [/* @__PURE__ */ (0, H.jsxs)(Ai, {
					label: B(e, "portal.jobDetails.detail.additional.select"),
					"data-additional-field": !0,
					value: r,
					onChange: (e) => {
						a(e.currentTarget.value);
					},
					children: [/* @__PURE__ */ (0, H.jsx)("option", {
						value: "",
						children: B(e, "portal.jobDetails.detail.additional.placeholder")
					}), l.map((t) => /* @__PURE__ */ (0, H.jsx)("option", {
						value: t,
						children: B(e, `needsFix.field.${t}`)
					}, t))]
				}), /* @__PURE__ */ (0, H.jsx)(U, {
					disabled: r === "",
					onClick: o,
					children: B(e, "portal.jobDetails.detail.additional.add")
				})]
			}),
			/* @__PURE__ */ (0, H.jsx)("div", {
				className: "p-job-detail-fields",
				children: n.map((t) => /* @__PURE__ */ (0, H.jsxs)("article", {
					className: "p-job-detail-field",
					children: [
						/* @__PURE__ */ (0, H.jsxs)("div", {
							className: "p-job-detail-field-heading",
							children: [/* @__PURE__ */ (0, H.jsx)("h4", { children: B(e, `needsFix.field.${t}`) }), /* @__PURE__ */ (0, H.jsx)(G, {
								tone: "info",
								children: B(e, "portal.jobDetails.detail.additional.added")
							})]
						}),
						/* @__PURE__ */ (0, H.jsxs)("div", {
							className: "p-job-detail-comparison",
							children: [/* @__PURE__ */ (0, H.jsxs)("div", { children: [/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.jobDetails.detail.original") }), /* @__PURE__ */ (0, H.jsx)("strong", { children: i.original[t] || B(e, "portal.jobDetails.detail.notProvided") })] }), /* @__PURE__ */ (0, H.jsx)(Ni, {
								label: B(e, "portal.jobDetails.detail.proposed"),
								"data-field-key": t,
								value: i.values[t] ?? "",
								onInput: (e) => {
									s(t, e.currentTarget.value);
								}
							})]
						}),
						/* @__PURE__ */ (0, H.jsx)(U, {
							size: "sm",
							variant: "ghost",
							onClick: () => {
								c(t);
							},
							children: B(e, "portal.jobDetails.detail.additional.remove")
						})
					]
				}, t))
			})
		]
	});
}
//#endregion
//#region src/views/job-details/IssueFields.tsx
function co(e, t, n) {
	let r = new Set(e.map((e) => e.field));
	return !n && t !== null && Object.keys(t).forEach((e) => {
		v.includes(e) && r.add(e);
	}), [...r];
}
function lo({ locale: e, issues: t, state: n, editing: r, savedValues: i, onChange: a }) {
	let o = co(t, i, r);
	return /* @__PURE__ */ (0, H.jsxs)("section", {
		className: "p-job-detail-section",
		"aria-labelledby": "p-job-issue-fields-title",
		children: [
			/* @__PURE__ */ (0, H.jsx)("h3", {
				id: "p-job-issue-fields-title",
				children: B(e, "portal.jobDetails.detail.issueFields", { count: o.length })
			}),
			o.length === 0 ? /* @__PURE__ */ (0, H.jsx)("p", {
				className: "p-job-detail-none",
				children: B(e, "portal.jobDetails.detail.issueFieldsNone")
			}) : null,
			/* @__PURE__ */ (0, H.jsx)("div", {
				className: "p-job-detail-fields",
				children: o.map((o) => {
					let s = n.original[o] ?? "", c = i !== null && Object.prototype.hasOwnProperty.call(i, o), l = c ? i[o] ?? "" : n.values[o] ?? "", u = (n.values[o] ?? "") !== s, d = t.filter((e) => e.field === o), f = r && u ? "portal.jobDetails.detail.status.unsaved" : c ? d.length > 0 ? "portal.jobDetails.detail.status.error" : "portal.jobDetails.detail.status.validated" : "portal.jobDetails.detail.status.unresolved", p = r && u ? "warning" : c && d.length === 0 ? "success" : "danger";
					return /* @__PURE__ */ (0, H.jsxs)("article", {
						className: "p-job-detail-field",
						"data-field": o,
						children: [
							/* @__PURE__ */ (0, H.jsxs)("div", {
								className: "p-job-detail-field-heading",
								children: [/* @__PURE__ */ (0, H.jsx)("h4", { children: B(e, `needsFix.field.${o}`) }), /* @__PURE__ */ (0, H.jsx)(G, {
									tone: p,
									children: B(e, f)
								})]
							}),
							/* @__PURE__ */ (0, H.jsxs)("div", {
								className: "p-job-detail-comparison",
								children: [/* @__PURE__ */ (0, H.jsxs)("div", { children: [/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.jobDetails.detail.original") }), /* @__PURE__ */ (0, H.jsx)("strong", { children: s || B(e, "portal.jobDetails.detail.notProvided") })] }), r ? /* @__PURE__ */ (0, H.jsx)(Ni, {
									label: B(e, "portal.jobDetails.detail.proposed"),
									"data-field-key": o,
									value: l,
									onInput: (e) => {
										a(o, e.currentTarget.value);
									}
								}) : c ? /* @__PURE__ */ (0, H.jsxs)("div", { children: [/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.jobDetails.detail.proposed") }), /* @__PURE__ */ (0, H.jsx)("strong", { children: l || B(e, "portal.jobDetails.detail.notProvided") })] }) : null]
							}),
							/* @__PURE__ */ (0, H.jsx)("ul", {
								className: "p-job-detail-issues",
								children: d.map((t) => /* @__PURE__ */ (0, H.jsx)("li", { children: B(e, `needsFix.issue.${t.code}`) }, `${o}-${t.code}`))
							})
						]
					}, o);
				})
			})
		]
	});
}
//#endregion
//#region src/views/job-details/RecordDetail.tsx
var uo = [
	{
		key: "identity",
		fields: [
			"fullLegalName",
			"dateOfBirth",
			"nationalities",
			"countryOfResidence"
		]
	},
	{
		key: "document",
		fields: [
			"documentType",
			"documentNumber",
			"issuingCountry",
			"issueDate",
			"expiryDate",
			"documentStatus"
		]
	},
	{
		key: "contact",
		fields: [
			"emailAddress",
			"emailType",
			"emailPreferred",
			"emailVerified",
			"countryCallingCode",
			"mobileNumber",
			"phoneType",
			"mobilePreferred",
			"mobileVerified"
		]
	},
	{
		key: "address",
		fields: [
			"addressType",
			"addressLine1",
			"addressLine2",
			"building",
			"unit",
			"city",
			"stateProvince",
			"postalCode",
			"countryCode",
			"effectiveFrom",
			"effectiveTo"
		]
	}
];
function fo(e, t) {
	return JSON.stringify({
		values: e?.values ?? {},
		additionalFields: t
	});
}
function po({ client: e, jobId: t, rowNumber: n, locale: r, origin: i, record: a, onBack: o, onDirtyChange: s, onSaved: l, onDeleted: u, onOpenJob: d }) {
	let [f, p] = (0, c.useState)(null), [m, h] = (0, c.useState)(null), [g, _] = (0, c.useState)(0), [y, b] = (0, c.useReducer)((e, t) => Tn(e, t), null), [x, S] = (0, c.useState)(!1), [C, w] = (0, c.useState)([]), [T, E] = (0, c.useState)(""), [D, O] = (0, c.useState)(!1), [k, A] = (0, c.useState)(null), [ee, j] = (0, c.useState)(!1), [te, M] = (0, c.useState)(!1), [N, ne] = (0, c.useState)(!1), [re, ie] = (0, c.useState)(!1), P = (0, c.useRef)(!1), ae = (0, c.useRef)("");
	(0, c.useEffect)(() => {
		let r = new AbortController();
		return p(null), h(null), e.getNeedsFixRecord(t, n).then((e) => {
			r.signal.aborted || p(e);
		}, (e) => {
			r.signal.aborted || h(e);
		}), () => {
			r.abort();
		};
	}, [
		e,
		t,
		i,
		g,
		n
	]), (0, c.useEffect)(() => {
		if (f === null) return;
		b({
			kind: "LOAD",
			record: f
		});
		let e = new Set(f.editor.fieldIssues.map((e) => e.field));
		w(Object.keys(f.savedValues ?? {}).filter((t) => !e.has(t))), S(!1), ie(!1), ae.current = JSON.stringify({
			values: {
				...f.editor.values,
				...f.savedValues ?? {}
			},
			additionalFields: Object.keys(f.savedValues ?? {}).filter((t) => !e.has(t))
		});
	}, [f]);
	let oe = (0, c.useMemo)(() => x && fo(y, C) !== ae.current, [
		C,
		y,
		x
	]);
	function se() {
		ae.current = fo(y, C), j(!1), S(!0);
	}
	(0, c.useEffect)(() => (s(oe), () => {
		s(!1);
	}), [oe, s]);
	function ce() {
		oe ? M(!0) : o();
	}
	function le() {
		f !== null && b({
			kind: "LOAD",
			record: f
		}), w([]), E(""), S(!1), A(null);
	}
	async function ue() {
		if (!(f === null || y === null || P.current)) {
			P.current = !0, O(!0), A(null), j(!1);
			try {
				let n = await e.saveRecordFix(t, f.rowNumber, En(y, f.conflicts));
				p(n), j(!0), l();
			} catch (e) {
				A(za(r, e, "portal.jobDetails.detail.saveError"));
			} finally {
				P.current = !1, O(!1);
			}
		}
	}
	async function de() {
		if (!(f === null || P.current)) {
			P.current = !0, O(!0), A(null);
			try {
				await e.deleteRecord(t, f.rowNumber), ne(!1), u();
			} catch (e) {
				A(za(r, e, "portal.jobDetails.dismiss.error"));
			} finally {
				P.current = !1, O(!1);
			}
		}
	}
	let fe = B(r, i === "attention" ? "portal.jobDetails.detail.backAttention" : "portal.jobDetails.records.back");
	if (m !== null) return /* @__PURE__ */ (0, H.jsx)(li, {
		locale: r,
		message: B(r, "portal.jobDetails.detail.loadError"),
		onRetry: () => {
			_((e) => e + 1);
		}
	});
	if (f === null || y === null) return /* @__PURE__ */ (0, H.jsx)(bi, { label: B(r, "portal.jobDetails.detail.loading") });
	let pe = f, F = i === "records" || pe.state === "AWAITING_REVIEW" || pe.conflicts.length > 0, I = i === "records" && a !== null ? eo(r, a) : Di(pe.state), me = pe.editor.fieldIssues.map((e) => e.field), L = i === "attention" || me.length > 0 || Object.keys(pe.savedValues ?? {}).length > 0, he = a === null ? null : to(r, a), ge = a?.supersededByJobId ?? null, _e = pe.reasonDetail.trim(), ve = _e !== "" && _e !== pe.reasonSummary.trim();
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "p-job-record-detail",
		children: [
			/* @__PURE__ */ (0, H.jsxs)("div", {
				className: "p-job-detail-toolbar",
				children: [/* @__PURE__ */ (0, H.jsx)(U, {
					variant: "ghost",
					onClick: ce,
					children: fe
				}), !F && !x ? /* @__PURE__ */ (0, H.jsxs)("div", {
					className: "p-job-detail-toolbar-actions",
					children: [N ? null : /* @__PURE__ */ (0, H.jsx)(U, {
						variant: "danger",
						onClick: () => {
							ne(!0);
						},
						children: B(r, "portal.jobDetails.dismiss.action")
					}), /* @__PURE__ */ (0, H.jsx)(U, {
						variant: "primary",
						onClick: se,
						children: B(r, "portal.jobDetails.detail.edit")
					})]
				}) : null]
			}),
			/* @__PURE__ */ (0, H.jsx)("h2", {
				tabIndex: -1,
				children: B(r, "portal.jobDetails.records.detailTitle", { row: n })
			}),
			/* @__PURE__ */ (0, H.jsxs)("div", {
				className: "p-job-detail-summary",
				children: [
					/* @__PURE__ */ (0, H.jsxs)("div", { children: [/* @__PURE__ */ (0, H.jsx)("span", { children: B(r, "portal.jobDetails.detail.name") }), /* @__PURE__ */ (0, H.jsx)("strong", { children: pe.displayName || (a?.displayName ?? "-") })] }),
					/* @__PURE__ */ (0, H.jsxs)("div", { children: [
						/* @__PURE__ */ (0, H.jsx)("span", { children: B(r, "portal.jobDetails.detail.state") }),
						/* @__PURE__ */ (0, H.jsx)(G, {
							tone: I.tone,
							children: I.label
						}),
						i === "records" && ge !== null ? /* @__PURE__ */ (0, H.jsx)(U, {
							variant: "ghost",
							size: "sm",
							onClick: () => {
								d(ge);
							},
							children: B(r, "portal.jobDetails.records.correctedBy", { jobId: ge })
						}) : null
					] }),
					i === "records" ? /* @__PURE__ */ (0, H.jsxs)("div", { children: [/* @__PURE__ */ (0, H.jsx)("span", { children: B(r, "portal.jobDetails.detail.outcome") }), /* @__PURE__ */ (0, H.jsx)("strong", { children: he ?? "-" })] }) : null,
					/* @__PURE__ */ (0, H.jsxs)("div", { children: [/* @__PURE__ */ (0, H.jsx)("span", { children: B(r, "portal.jobDetails.detail.reason") }), /* @__PURE__ */ (0, H.jsx)("strong", { children: pe.reasonSummary || "-" })] })
				]
			}),
			pe.state === "AWAITING_REVIEW" ? /* @__PURE__ */ (0, H.jsx)(hi, {
				tone: "info",
				children: B(r, "portal.jobDetails.attention.withCmp")
			}) : null,
			pe.conflicts.length > 0 ? /* @__PURE__ */ (0, H.jsx)(hi, {
				tone: "warning",
				children: B(r, "portal.jobDetails.detail.conflictUnavailable")
			}) : null,
			k === null ? null : /* @__PURE__ */ (0, H.jsx)(hi, {
				tone: "error",
				children: k
			}),
			ee ? /* @__PURE__ */ (0, H.jsx)(hi, {
				tone: "success",
				children: B(r, "portal.jobDetails.detail.saved")
			}) : null,
			ve ? /* @__PURE__ */ (0, H.jsxs)("section", {
				className: "p-job-detail-section",
				children: [/* @__PURE__ */ (0, H.jsx)("h3", { children: B(r, "portal.jobDetails.detail.safeEvidence") }), /* @__PURE__ */ (0, H.jsx)("p", { children: pe.reasonDetail })]
			}) : null,
			L ? /* @__PURE__ */ (0, H.jsx)(lo, {
				locale: r,
				issues: pe.editor.fieldIssues,
				state: y,
				editing: x,
				savedValues: pe.savedValues,
				onChange: (e, t) => {
					b({
						kind: "SET_FIELD",
						key: e,
						value: t
					});
				}
			}) : null,
			re ? /* @__PURE__ */ (0, H.jsxs)("section", {
				className: "p-job-detail-section",
				"aria-labelledby": "p-job-profile-fields-title",
				children: [/* @__PURE__ */ (0, H.jsx)("h3", {
					id: "p-job-profile-fields-title",
					children: B(r, "portal.jobDetails.detail.profileFields")
				}), /* @__PURE__ */ (0, H.jsx)("div", {
					className: "p-job-profile-groups",
					children: uo.map((e) => {
						let t = e.fields.filter((e) => !me.includes(e) && !C.includes(e));
						return /* @__PURE__ */ (0, H.jsxs)("section", {
							className: "p-job-profile-group",
							children: [/* @__PURE__ */ (0, H.jsx)("h4", { children: B(r, `portal.jobDetails.detail.group.${e.key}`) }), /* @__PURE__ */ (0, H.jsx)("dl", {
								className: "p-job-detail-values",
								children: t.map((e) => /* @__PURE__ */ (0, H.jsxs)("div", { children: [/* @__PURE__ */ (0, H.jsx)("dt", { children: B(r, `needsFix.field.${e}`) }), /* @__PURE__ */ (0, H.jsx)("dd", { children: y.values[e] || B(r, "portal.jobDetails.detail.notProvided") })] }, e))
							})]
						}, e.key);
					})
				})]
			}) : /* @__PURE__ */ (0, H.jsx)(U, {
				variant: "secondary",
				onClick: () => {
					ie(!0);
				},
				children: B(r, "portal.jobDetails.detail.showAll", { count: v.length })
			}),
			x ? /* @__PURE__ */ (0, H.jsx)(so, {
				locale: r,
				issueFields: me,
				fields: C,
				selectedField: T,
				state: y,
				onSelectedField: E,
				onAdd: () => {
					T !== "" && (w((e) => [...e, T]), E(""));
				},
				onChange: (e, t) => {
					b({
						kind: "SET_FIELD",
						key: e,
						value: t
					});
				},
				onRemove: (e) => {
					b({
						kind: "SET_FIELD",
						key: e,
						value: y.original[e] ?? ""
					}), w((t) => t.filter((t) => t !== e));
				}
			}) : null,
			x ? /* @__PURE__ */ (0, H.jsxs)("div", {
				className: "p-job-detail-actions",
				children: [/* @__PURE__ */ (0, H.jsx)(U, {
					disabled: D,
					onClick: le,
					children: B(r, "portal.jobDetails.detail.discard")
				}), /* @__PURE__ */ (0, H.jsx)(U, {
					variant: "primary",
					busy: D,
					onClick: () => {
						ue();
					},
					children: B(r, "portal.jobDetails.detail.save")
				})]
			}) : null,
			/* @__PURE__ */ (0, H.jsx)(ai, {
				open: te,
				title: B(r, "portal.jobDetails.detail.leave.title"),
				description: B(r, "portal.jobDetails.detail.leave.description"),
				confirmLabel: B(r, "portal.jobDetails.detail.leave.confirm"),
				cancelLabel: B(r, "portal.jobDetails.detail.leave.cancel"),
				danger: !0,
				onConfirm: () => {
					M(!1), o();
				},
				onCancel: () => {
					M(!1);
				}
			}),
			/* @__PURE__ */ (0, H.jsx)(La, {
				locale: r,
				open: N,
				busy: D,
				onConfirm: () => {
					de();
				},
				onCancel: () => {
					ne(!1);
				}
			})
		]
	});
}
//#endregion
//#region src/views/job-details/correction-eligibility.ts
function mo(e) {
	return e.state !== "AWAITING_REVIEW" && e.holdReasons.every((e) => e === "INVESTIGATE_STATE");
}
//#endregion
//#region src/views/job-details/SubmitCorrectionsDialog.tsx
function X(e) {
	return new Set(e.items.filter((e) => e.state === "NEEDS_FIX" && e.defaultSelected && mo(e)).map((e) => e.rowNumber));
}
function ho({ client: e, jobId: t, locale: n, open: r, onClose: i, onSubmitted: a }) {
	let [o, s] = (0, c.useState)(null), [l, u] = (0, c.useState)({}), [d, f] = (0, c.useState)(/* @__PURE__ */ new Set()), [p, m] = (0, c.useState)(!1), [h, g] = (0, c.useState)(null), [_, v] = (0, c.useState)(null), [y, b] = (0, c.useState)(!1), [x, S] = (0, c.useState)(0), C = (0, c.useRef)(!1);
	(0, c.useEffect)(() => {
		if (!r) return;
		let i = new AbortController();
		return s(null), g(null), v(null), m(!1), e.getCorrectionsPreview(t).then(async (n) => {
			let r = await Promise.all(n.items.filter((e) => e.state !== "AWAITING_REVIEW").map(async (n) => {
				try {
					let r = await e.getNeedsFixRecord(t, n.rowNumber);
					return [n.rowNumber, Object.keys(r.savedValues ?? {})];
				} catch {
					return [n.rowNumber, []];
				}
			}));
			if (i.signal.aborted) return;
			let a = {};
			for (let [e, t] of r) a[e] = t;
			s(n), f(X(n)), u(a);
		}, (e) => {
			i.signal.aborted || g(za(n, e, "portal.jobDetails.submit.loadError"));
		}), () => {
			i.abort();
		};
	}, [
		e,
		t,
		n,
		r,
		x
	]);
	let w = (0, c.useMemo)(() => o?.items.some((e) => e.state === "INVESTIGATE" && d.has(e.rowNumber)) ?? !1, [o, d]), T = d.size === 0 || y || w && !p;
	function E(e) {
		!mo(e) || y || (f((t) => {
			let n = new Set(t);
			return n.has(e.rowNumber) ? n.delete(e.rowNumber) : n.add(e.rowNumber), n;
		}), e.state === "INVESTIGATE" && m(!1));
	}
	async function D() {
		if (!(T || C.current)) {
			C.current = !0, b(!0), v(null);
			try {
				a((await e.submitCorrections(t, [...d].sort((e, t) => e - t))).jobId);
			} catch (e) {
				if (e instanceof R && e.envelope.code === "DUPLICATE_CORRECTION") {
					let t = e.envelope.params?.existingJobId;
					if (typeof t == "string" && t !== "") {
						a(t);
						return;
					}
				}
				v(za(n, e, "portal.jobDetails.submit.error"));
			} finally {
				C.current = !1, b(!1);
			}
		}
	}
	return r ? /* @__PURE__ */ (0, H.jsx)(xn, {
		title: B(n, "portal.jobDetails.submit.title"),
		description: B(n, "portal.jobDetails.submit.description"),
		closeLabel: B(n, "portal.jobDetails.submit.close"),
		initialFocusSelector: "[data-correction-row] input:not([disabled])",
		busy: y,
		onClose: i,
		children: /* @__PURE__ */ (0, H.jsx)("div", {
			className: "p-job-submit-dialog",
			children: h === null ? o === null ? /* @__PURE__ */ (0, H.jsx)(bi, { label: B(n, "portal.jobDetails.submit.loading") }) : /* @__PURE__ */ (0, H.jsxs)(H.Fragment, { children: [
				_ === null ? null : /* @__PURE__ */ (0, H.jsx)(hi, {
					tone: "error",
					children: _
				}),
				/* @__PURE__ */ (0, H.jsx)("ul", {
					className: "p-job-submit-list",
					children: o.items.map((e) => {
						let t = Di(e.state), r = mo(e);
						return /* @__PURE__ */ (0, H.jsxs)("li", {
							"data-correction-row": e.rowNumber,
							children: [
								/* @__PURE__ */ (0, H.jsxs)("label", { children: [
									/* @__PURE__ */ (0, H.jsx)("input", {
										type: "checkbox",
										"data-row-number": e.rowNumber,
										checked: d.has(e.rowNumber),
										disabled: !r || y,
										onChange: () => {
											E(e);
										}
									}),
									/* @__PURE__ */ (0, H.jsx)("span", { children: B(n, "portal.jobDetails.submit.row", { row: e.rowNumber }) }),
									/* @__PURE__ */ (0, H.jsx)("strong", { children: e.displayName })
								] }),
								/* @__PURE__ */ (0, H.jsx)(G, {
									tone: t.tone,
									children: t.label
								}),
								/* @__PURE__ */ (0, H.jsx)("p", { children: B(n, "portal.jobDetails.submit.summary", {
									changed: e.summary.changed + e.summary.cleared,
									added: e.summary.added
								}) }),
								(l[e.rowNumber] ?? []).length === 0 ? null : /* @__PURE__ */ (0, H.jsx)("ul", {
									className: "p-job-submit-fields",
									children: (l[e.rowNumber] ?? []).map((e) => /* @__PURE__ */ (0, H.jsx)("li", { children: B(n, `needsFix.field.${e}`) }, e))
								}),
								r ? null : /* @__PURE__ */ (0, H.jsx)("p", {
									className: "p-job-submit-held",
									children: B(n, "portal.jobDetails.submit.notEligible")
								})
							]
						}, e.rowNumber);
					})
				}),
				w ? /* @__PURE__ */ (0, H.jsxs)("label", {
					className: "p-job-submit-acknowledgement",
					children: [/* @__PURE__ */ (0, H.jsx)("input", {
						type: "checkbox",
						"data-action": "acknowledge-investigate",
						checked: p,
						disabled: y,
						onChange: (e) => {
							m(e.currentTarget.checked);
						}
					}), B(n, "portal.jobDetails.submit.investigateAck")]
				}) : null,
				/* @__PURE__ */ (0, H.jsxs)("div", {
					className: "p-job-submit-actions",
					children: [/* @__PURE__ */ (0, H.jsx)(U, {
						disabled: y,
						onClick: i,
						children: B(n, "portal.jobDetails.submit.cancel")
					}), /* @__PURE__ */ (0, H.jsx)(U, {
						variant: "primary",
						"data-action": "submit-corrections",
						busy: y,
						disabled: T,
						onClick: () => {
							D();
						},
						children: B(n, "portal.jobDetails.submit.confirm", { count: d.size })
					})]
				})
			] }) : /* @__PURE__ */ (0, H.jsx)(hi, {
				tone: "error",
				actionLabel: B(n, "portal.ui.retry"),
				onAction: () => {
					S((e) => e + 1);
				},
				children: h
			})
		})
	}) : /* @__PURE__ */ (0, H.jsx)(H.Fragment, {});
}
//#endregion
//#region src/views/job-details/job-target.ts
function go(e, t) {
	return t !== void 0 && e.includes(t);
}
function _o(e, t) {
	return e === "records" ? go(Ar, t) ? t : "all" : e === "attention" ? go(kr, t) ? t : "all" : null;
}
function vo(e) {
	let t = e.params;
	if (t?.jobId === void 0) throw Error("Job Details target requires a jobId.");
	let n = t.tab ?? "overview";
	return {
		jobId: t.jobId,
		tab: n,
		filter: _o(n, t.filter),
		pageNumber: t.pageNumber ?? 1,
		row: t.row ?? null
	};
}
function yo(e) {
	let t = _o(e.tab, e.filter ?? void 0);
	return {
		page: "job-details",
		params: {
			jobId: e.jobId,
			tab: e.tab,
			...t === null ? {} : { filter: t },
			pageNumber: e.pageNumber,
			...e.row === null ? {} : { row: e.row }
		}
	};
}
function bo(e, t) {
	return yo({
		...e,
		tab: t,
		filter: _o(t, void 0),
		pageNumber: 1,
		row: null
	});
}
function Z(e, t) {
	return yo({
		...e,
		filter: t,
		pageNumber: 1,
		row: null
	});
}
function xo(e, t) {
	return yo({
		...e,
		pageNumber: t,
		row: null
	});
}
function So(e, t) {
	return yo({
		...e,
		row: t
	});
}
//#endregion
//#region src/views/job-details/useJobWorkspace.ts
function Co(e) {
	return e instanceof R && e.status === 404 && e.envelope.code === "JOB_NOT_FOUND";
}
function wo(e) {
	return [
		e.total,
		e.pending,
		e.succeeded,
		e.failed,
		e.skipped,
		e.delivery.pending,
		e.delivery.sent,
		e.delivery.resolved,
		e.delivery.needsFix,
		e.delivery.awaitingReview,
		e.delivery.investigate
	].join("|");
}
function To(e) {
	switch (e) {
		case "pending": return "PENDING";
		case "sent": return "SENT";
		case "resolved": return "RESOLVED";
		case "needs-fix": return "NEEDS_FIX";
		case "investigate": return "INVESTIGATE";
		case "awaiting-review": return "AWAITING_REVIEW";
		default: return;
	}
}
function Eo({ client: e, jobId: t, tab: n, filter: r, pageNumber: i, recordStatus: a, onBulkCompleted: o }) {
	let [s, l] = (0, c.useState)(null), [u, d] = (0, c.useState)(null), [f, p] = (0, c.useState)(null), [m, h] = (0, c.useState)(null), [g, _] = (0, c.useState)(!1), [v, y] = (0, c.useState)(!1), [b, x] = (0, c.useState)(null), [S, C] = (0, c.useState)(0), w = (0, c.useRef)(/* @__PURE__ */ new Set()), T = (0, c.useRef)(o), E = (0, c.useRef)(() => {}), D = (0, c.useCallback)(() => {
		C((e) => e + 1), E.current();
	}, []);
	(0, c.useEffect)(() => {
		T.current = o;
	}, [o]), (0, c.useEffect)(() => {
		let n, r = new AbortController(), i = !1, a = !1, o = kt;
		l(null), p(null), _(!1), y(!1), x(null);
		function s() {
			return r.signal.aborted;
		}
		function c() {
			clearTimeout(n), n = void 0;
		}
		function u(e) {
			s() || document.hidden || (c(), n = setTimeout(() => {
				n = void 0, d();
			}, e));
		}
		async function d() {
			if (s() || document.hidden || i) return;
			i = !0;
			let n;
			try {
				n = await e.getBulkJob(t);
			} catch (e) {
				if (i = !1, s()) return;
				if (Co(e)) {
					c(), a = !1, l(null), p(null), _(!0), y(!1);
					return;
				}
				if (p(e), y(!0), a) a = !1, o = kt, d();
				else {
					let e = o;
					o = Math.min(o * 2, At), u(e);
				}
				return;
			}
			if (i = !1, s()) return;
			l(n), p(null), _(!1), y(!1), x(Date.now()), o = kt;
			let r = jt.includes(n.status);
			r && !w.current.has(n.jobId) && (w.current.add(n.jobId), T.current(n)), a ? (a = !1, d()) : r || u(kt);
		}
		function f() {
			c(), document.hidden || d();
		}
		return E.current = () => {
			s() || (c(), o = kt, !document.hidden && (i ? a = !0 : d()));
		}, document.hidden || d(), document.addEventListener("visibilitychange", f), () => {
			r.abort(), E.current = () => {}, c(), document.removeEventListener("visibilitychange", f);
		};
	}, [e, t]);
	let O = (0, c.useMemo)(() => s?.jobId === t ? wo(s.counts) : null, [s, t]);
	return (0, c.useEffect)(() => {
		let o = new AbortController(), c = s?.jobId === t && O !== null;
		if (n !== "records" || !c) return d(null), h(null), () => {
			o.abort();
		};
		d(null), h(null);
		let l = To(r), u = {
			...a === "ALL" ? {} : { status: a },
			...l === void 0 ? {} : { state: l },
			page: i,
			pageSize: 10
		};
		return e.listBulkJobRecords(t, u).then((e) => {
			o.signal.aborted || d(e);
		}, (e) => {
			o.signal.aborted || h(e);
		}), () => {
			o.abort();
		};
	}, [
		e,
		O,
		r,
		s?.jobId,
		t,
		i,
		a,
		S,
		n
	]), {
		job: s,
		records: u,
		jobError: f,
		recordsError: m,
		notFound: g,
		updatesInterrupted: v,
		lastUpdatedAt: b,
		refresh: D
	};
}
//#endregion
//#region src/views/job-details/JobDetailsPage.tsx
function Do({ props: e, location: t, idTypeLabels: n }) {
	let { client: r, locale: i, navigate: a, onBulkCompleted: o } = e, [s, l] = (0, c.useState)("ALL"), [u, d] = (0, c.useState)(null), [f, p] = (0, c.useState)(null), [m, h] = (0, c.useState)(0), [g, _] = (0, c.useState)(null), [v, y] = (0, c.useState)(0), [b, x] = (0, c.useState)(!1), [S, C] = (0, c.useState)(!1), [w, T] = (0, c.useState)(null), E = (0, c.useRef)(!1), D = Eo({
		client: r,
		jobId: t.jobId,
		tab: t.tab,
		filter: t.filter,
		pageNumber: t.pageNumber,
		recordStatus: s,
		onBulkCompleted: o
	}), O = D.job === null ? null : Ya(D.job).cards.needsAttention;
	(0, c.useEffect)(() => {
		let e = new AbortController();
		return d(null), r.listDeletedRecords(t.jobId).then((t) => {
			e.signal.aborted || d(t.length);
		}, () => {
			e.signal.aborted || d(null);
		}), () => {
			e.abort();
		};
	}, [r, t.jobId]), (0, c.useEffect)(() => {
		let e = new AbortController();
		return _(null), r.getBulkJobLineage(t.jobId).then((t) => {
			e.signal.aborted || _(t);
		}, () => {
			e.signal.aborted || _(null);
		}), () => {
			e.abort();
		};
	}, [
		r,
		v,
		t.jobId
	]), (0, c.useEffect)(() => {
		let e = new AbortController();
		return p(null), O === null || O === 0 || r.getCorrectionsPreview(t.jobId).then((t) => {
			e.signal.aborted || p(t);
		}, () => {
			e.signal.aborted || p(null);
		}), () => {
			e.abort();
		};
	}, [
		r,
		m,
		t.jobId,
		O
	]);
	let k = (0, c.useMemo)(() => new Set(f?.items.map((e) => e.rowNumber) ?? []), [f]);
	if (D.notFound) return /* @__PURE__ */ (0, H.jsx)("section", {
		className: "p-job-page",
		children: /* @__PURE__ */ (0, H.jsx)(ci, {
			title: B(i, "portal.jobDetails.notFound.title"),
			description: B(i, "portal.jobDetails.notFound.description"),
			actionLabel: B(i, "portal.jobDetails.backDashboard"),
			onAction: () => {
				a({ page: "dashboard" });
			}
		})
	});
	if (D.job === null) return /* @__PURE__ */ (0, H.jsx)("section", {
		className: "p-job-page",
		children: D.jobError === null ? /* @__PURE__ */ (0, H.jsx)(bi, { label: B(i, "portal.jobDetails.loading") }) : /* @__PURE__ */ (0, H.jsx)(li, {
			locale: i,
			title: B(i, "portal.jobDetails.loadError.title"),
			message: B(i, "portal.jobDetails.loadError.message"),
			onRetry: D.refresh
		})
	});
	let A = D.job, ee = Ya(A), j = f === null ? null : f.items.filter(mo).length;
	function te() {
		h((e) => e + 1);
	}
	async function M() {
		try {
			let e = await r.listDeletedRecords(A.jobId);
			d(e.length);
		} catch {
			d(null);
		}
	}
	function N() {
		D.refresh(), M(), te();
	}
	function ne() {
		D.refresh(), y((e) => e + 1);
	}
	let re = [
		{
			value: "overview",
			label: B(i, "portal.jobDetails.tabs.overview"),
			panelId: "p-job-panel-overview"
		},
		{
			value: "records",
			label: B(i, "portal.jobDetails.tabs.records"),
			panelId: "p-job-panel-records",
			count: A.counts.total
		},
		{
			value: "attention",
			label: B(i, "portal.jobDetails.tabs.attention"),
			panelId: "p-job-panel-attention",
			count: ee.cards.needsAttention
		},
		{
			value: "deleted",
			label: B(i, "portal.jobDetails.tabs.deleted"),
			panelId: "p-job-panel-deleted",
			count: u
		}
	];
	function ie(e) {
		a(bo(t, e));
	}
	function P(e) {
		a(yo({
			...t,
			tab: "records",
			filter: e,
			pageNumber: 1,
			row: null
		}));
	}
	async function ae() {
		if (!E.current) {
			E.current = !0, C(!0), T(null);
			try {
				let e = await r.downloadRejectionReport(A.jobId), t = URL.createObjectURL(e.blob), n = document.createElement("a");
				n.href = t, n.download = e.fileName ?? `${A.jobId}-issues.csv`, n.click(), globalThis.setTimeout(() => {
					URL.revokeObjectURL(t);
				}, 0);
			} catch (e) {
				T(za(i, e, "portal.jobDetails.report.error"));
			} finally {
				E.current = !1, C(!1);
			}
		}
	}
	let oe = [
		"COMPLETED",
		"COMPLETED_WITH_ERRORS",
		"FAILED",
		"VALIDATION_FAILED",
		"CANCELLED"
	].includes(A.status), se = (A.counts.failed ?? 0) + (A.counts.skipped ?? 0) + (ee.cards.needsAttention ?? 0) > 0;
	return /* @__PURE__ */ (0, H.jsxs)("section", {
		className: "p-job-page",
		children: [
			/* @__PURE__ */ (0, H.jsx)(Wa, {
				locale: i,
				job: A,
				lastUpdatedAt: D.lastUpdatedAt,
				updatesInterrupted: D.updatesInterrupted,
				onDashboard: () => {
					a({ page: "dashboard" });
				},
				onRefresh: ne,
				onUpload: () => {
					a({ page: "upload" });
				},
				onSubmitCorrections: () => {
					x(!0);
				},
				submitCount: j,
				submitDisabled: (ee.cards.needsAttention ?? 0) === 0 || j === 0,
				onDownloadReport: () => {
					ae();
				},
				downloadBusy: S,
				downloadDisabled: !oe || !se
			}),
			w === null ? null : /* @__PURE__ */ (0, H.jsx)(hi, {
				tone: "error",
				children: w
			}),
			/* @__PURE__ */ (0, H.jsx)("div", {
				className: "p-job-tabs",
				children: /* @__PURE__ */ (0, H.jsx)(ji, {
					ariaLabel: B(i, "portal.jobDetails.tabs.label"),
					items: re,
					value: t.tab,
					onChange: ie
				})
			}),
			/* @__PURE__ */ (0, H.jsx)("section", {
				id: `p-job-panel-${t.tab}`,
				className: "p-job-panel",
				role: "tabpanel",
				"aria-label": re.find((e) => e.value === t.tab)?.label,
				tabIndex: 0,
				children: t.tab === "overview" ? /* @__PURE__ */ (0, H.jsx)($a, {
					locale: i,
					job: A,
					lineage: g,
					onRecords: P,
					onAttention: () => {
						a(yo({
							...t,
							tab: "attention",
							filter: "all",
							pageNumber: 1,
							row: null
						}));
					},
					onDashboard: () => {
						a({ page: "dashboard" });
					},
					onOpenJob: (e) => {
						a({
							page: "job-details",
							params: {
								jobId: e,
								tab: "overview",
								pageNumber: 1
							}
						});
					}
				}) : (t.tab === "records" || t.tab === "attention") && t.row !== null ? /* @__PURE__ */ (0, H.jsx)(po, {
					client: r,
					jobId: A.jobId,
					rowNumber: t.row,
					locale: i,
					origin: t.tab,
					record: D.records?.items.find((e) => e.rowNumber === t.row) ?? null,
					onBack: () => {
						a(So(t, null));
					},
					onDirtyChange: e.onDirtyChange,
					onSaved: () => {
						D.refresh(), te();
					},
					onDeleted: () => {
						N(), a(So(t, null));
					},
					onOpenJob: (e) => {
						a({
							page: "job-details",
							params: {
								jobId: e,
								tab: "overview",
								pageNumber: 1
							}
						});
					}
				}) : t.tab === "records" ? /* @__PURE__ */ (0, H.jsx)(oo, {
					locale: i,
					records: D.records,
					idTypeLabels: n,
					error: D.recordsError,
					stateFilter: t.filter,
					statusFilter: s,
					pageNumber: t.pageNumber,
					onStateFilter: (e) => {
						a(Z(t, e));
					},
					onStatusFilter: (e) => {
						l(e), a(xo(t, 1));
					},
					onPage: (e) => {
						a(xo(t, e));
					},
					onOpenRecord: (e) => {
						a(So(t, e));
					},
					onRetry: D.refresh
				}) : t.tab === "attention" ? /* @__PURE__ */ (0, H.jsx)(Ha, {
					client: r,
					jobId: A.jobId,
					locale: i,
					filter: t.filter,
					pageNumber: t.pageNumber,
					counts: {
						all: ee.cards.needsAttention ?? 0,
						needsFix: A.counts.delivery.needsFix ?? 0,
						investigate: A.counts.delivery.investigate ?? 0,
						awaitingReview: A.counts.delivery.awaitingReview ?? 0
					},
					onFilter: (e) => {
						a(Z(t, e));
					},
					onPage: (e) => {
						a(xo(t, e));
					},
					onOpenRecord: (e) => {
						a(So(t, e));
					},
					onDeleted: N,
					draftRows: k
				}) : /* @__PURE__ */ (0, H.jsx)(Ua, {
					client: r,
					jobId: A.jobId,
					locale: i,
					onCountChange: d,
					onRestored: () => {
						D.refresh(), te();
					}
				})
			}),
			/* @__PURE__ */ (0, H.jsx)(ho, {
				client: r,
				jobId: A.jobId,
				locale: i,
				open: b,
				onClose: () => {
					x(!1);
				},
				onSubmitted: (e) => {
					x(!1), a({
						page: "job-details",
						params: {
							jobId: e,
							tab: "overview",
							pageNumber: 1
						}
					});
				}
			})
		]
	});
}
function Oo(e) {
	let [t, n] = (0, c.useState)(/* @__PURE__ */ new Map());
	(0, c.useEffect)(() => {
		let t = new AbortController();
		return e.client.getIdTypes().then((e) => {
			t.signal.aborted || n(new Map(e.items.map((e) => [e.idType, e.label])));
		}, () => {
			t.signal.aborted || n(/* @__PURE__ */ new Map());
		}), () => {
			t.abort();
		};
	}, [e.client]);
	let r = vo(e.target);
	return /* @__PURE__ */ (0, H.jsx)(Do, {
		props: e,
		location: r,
		idTypeLabels: t
	}, r.jobId);
}
//#endregion
//#region src/views/next-phase/NextPhasePage.tsx
var ko = {
	"audit-history": "portal.shell.nav.auditHistory",
	"rules-setting": "portal.shell.nav.rulesSetting"
}, Ao = {
	"audit-history": "portal.app.nextPhase.auditDescription",
	"rules-setting": "portal.app.nextPhase.rulesDescription"
};
function jo({ locale: e, target: t, navigate: n }) {
	let r = ko[t.page] ?? "portal.shell.nextPhase.title", i = Ao[t.page] ?? "portal.app.nextPhase.defaultDescription";
	return /* @__PURE__ */ (0, H.jsx)("section", {
		className: "p-app-next-phase",
		children: /* @__PURE__ */ (0, H.jsxs)("div", {
			className: "p-app-next-phase-card",
			children: [
				/* @__PURE__ */ (0, H.jsx)("h1", {
					className: "p-app-next-phase-title",
					children: B(e, r)
				}),
				/* @__PURE__ */ (0, H.jsx)("strong", {
					className: "p-app-next-phase-kicker",
					children: B(e, "portal.shell.nextPhase.title")
				}),
				/* @__PURE__ */ (0, H.jsx)("p", {
					className: "p-app-next-phase-description",
					children: B(e, i)
				}),
				/* @__PURE__ */ (0, H.jsx)(U, {
					variant: "primary",
					onClick: () => {
						n({ page: "dashboard" });
					},
					children: B(e, "portal.app.backToDashboard")
				})
			]
		})
	});
}
//#endregion
//#region src/views/upload/FileDropZone.tsx
function Mo({ locale: e, file: t, format: n, limits: r, error: i, disabled: a, controlRef: o, onChoose: s, onRemove: l }) {
	let u = (0, c.useRef)(null);
	function d() {
		a || u.current?.click();
	}
	function f(e) {
		(e.key === "Enter" || e.key === " ") && (e.preventDefault(), d());
	}
	let p = /* @__PURE__ */ (0, H.jsx)("input", {
		ref: u,
		id: "p-upload-file-input",
		className: "p-upload-visually-hidden",
		type: "file",
		accept: or.join(","),
		disabled: a,
		tabIndex: -1,
		onClick: (e) => {
			e.stopPropagation();
		},
		onChange: (e) => {
			let t = e.currentTarget.files?.[0];
			t !== void 0 && s(t), e.currentTarget.value = "";
		}
	});
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "p-upload-file-field",
		children: [
			t === null ? /* @__PURE__ */ (0, H.jsxs)("div", {
				ref: o,
				id: "p-upload-file-control",
				className: "p-upload-drop-zone",
				role: "button",
				tabIndex: a ? -1 : 0,
				"aria-disabled": a || void 0,
				"aria-invalid": i !== null || void 0,
				"aria-describedby": i === null ? "p-upload-file-limits" : "p-upload-file-limits p-upload-file-error",
				onClick: d,
				onKeyDown: f,
				onDragOver: (e) => {
					a || e.preventDefault();
				},
				onDrop: (e) => {
					if (e.preventDefault(), !a) {
						let t = e.dataTransfer.files[0];
						t !== void 0 && s(t);
					}
				},
				children: [
					/* @__PURE__ */ (0, H.jsx)("span", {
						className: "p-upload-drop-icon",
						"aria-hidden": "true",
						children: "↑"
					}),
					/* @__PURE__ */ (0, H.jsx)("strong", { children: B(e, "portal.upload.file.drop") }),
					/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.upload.file.browse") }),
					p
				]
			}) : /* @__PURE__ */ (0, H.jsxs)("div", {
				ref: o,
				id: "p-upload-file-control",
				className: "p-upload-selected-file",
				tabIndex: -1,
				"aria-invalid": i !== null || void 0,
				"aria-describedby": i === null ? "p-upload-file-limits" : "p-upload-file-limits p-upload-file-error",
				children: [
					/* @__PURE__ */ (0, H.jsxs)("div", {
						className: "p-upload-file-copy",
						children: [/* @__PURE__ */ (0, H.jsx)("strong", { children: t.name }), /* @__PURE__ */ (0, H.jsxs)("span", { children: [
							Zt(t.size),
							" · ",
							n?.toUpperCase() ?? B(e, "portal.upload.file.unknownFormat")
						] })]
					}),
					/* @__PURE__ */ (0, H.jsxs)("div", {
						className: "p-upload-file-actions",
						children: [/* @__PURE__ */ (0, H.jsx)(U, {
							"data-action": "replace-file",
							size: "sm",
							disabled: a,
							onClick: d,
							children: B(e, "portal.upload.file.replace")
						}), /* @__PURE__ */ (0, H.jsx)(U, {
							"data-action": "remove-file",
							size: "sm",
							variant: "ghost",
							disabled: a,
							onClick: l,
							children: B(e, "portal.upload.file.remove")
						})]
					}),
					p
				]
			}),
			/* @__PURE__ */ (0, H.jsx)("div", {
				id: "p-upload-file-limits",
				className: "p-upload-limits",
				children: r.map((t) => /* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.upload.file.limit", {
					format: t.format === "xlsx" ? "Excel" : "CSV",
					maxBytes: Zt(t.maxBytes),
					maxRows: V(t.maxRows)
				}) }, t.format))
			}),
			i === null ? null : /* @__PURE__ */ (0, H.jsx)("p", {
				id: "p-upload-file-error",
				className: "p-upload-field-error",
				role: "alert",
				children: i
			})
		]
	});
}
//#endregion
//#region src/views/upload/UploadOptionsBand.tsx
function No({ locale: e, sourceSystem: t, reason: n, sourceError: r, reasonError: i, disabled: a, onSourceChange: o, onReasonChange: s }) {
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "p-upload-options-band",
		children: [/* @__PURE__ */ (0, H.jsxs)(Ai, {
			id: "p-upload-source",
			label: B(e, "portal.upload.source.label"),
			description: B(e, "portal.upload.source.description"),
			...r === null ? {} : { error: r },
			required: !0,
			disabled: a,
			value: t,
			onChange: (e) => {
				o(e.currentTarget.value);
			},
			children: [/* @__PURE__ */ (0, H.jsx)("option", {
				value: "",
				children: B(e, "portal.upload.source.placeholder")
			}), sr.map((t) => /* @__PURE__ */ (0, H.jsx)("option", {
				value: t,
				children: B(e, `upload.sourceSystem.option.${t}`)
			}, t))]
		}), /* @__PURE__ */ (0, H.jsx)(Mi, {
			id: "p-upload-reason",
			label: B(e, "portal.upload.reason.label"),
			description: B(e, "portal.upload.reason.description"),
			...i === null ? {} : { error: i },
			required: !0,
			disabled: a,
			value: n,
			maxLength: 500,
			onChange: (e) => {
				s(e.currentTarget.value);
			}
		})]
	});
}
//#endregion
//#region src/views/upload/UploadStatePanel.tsx
function Po({ locale: e, state: t, onOpenSubmittedJob: n, onOpenExistingJob: r, onChooseAnotherFile: i, onGoDashboard: a }) {
	if (t.status === "UPLOADING") {
		let n = t.progress?.percent ?? 0;
		return /* @__PURE__ */ (0, H.jsxs)("div", {
			className: "p-upload-state-panel",
			"aria-live": "polite",
			children: [/* @__PURE__ */ (0, H.jsx)("strong", { children: B(e, "portal.upload.state.uploading", { percent: n }) }), /* @__PURE__ */ (0, H.jsx)("div", {
				className: "p-upload-progress",
				role: "progressbar",
				"aria-label": B(e, "portal.upload.state.uploading", { percent: n }),
				"aria-valuemin": 0,
				"aria-valuemax": 100,
				"aria-valuenow": n,
				children: /* @__PURE__ */ (0, H.jsx)("span", { style: { width: `${String(n)}%` } })
			})]
		});
	}
	return t.status === "FINALISING" ? /* @__PURE__ */ (0, H.jsx)(hi, {
		tone: "info",
		children: B(e, "portal.upload.state.finalising")
	}) : t.status === "SUBMITTED" && t.response !== null ? /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "p-upload-terminal-state",
		children: [/* @__PURE__ */ (0, H.jsxs)(hi, {
			tone: "success",
			title: B(e, "portal.upload.state.submitted"),
			children: [/* @__PURE__ */ (0, H.jsx)("span", { children: B(e, "portal.upload.state.jobId", { jobId: t.response.jobId }) }), /* @__PURE__ */ (0, H.jsx)("span", {
				className: "p-upload-state-detail",
				children: B(e, "portal.upload.state.opening")
			})]
		}), /* @__PURE__ */ (0, H.jsx)("div", {
			className: "p-upload-terminal-action",
			children: /* @__PURE__ */ (0, H.jsx)(U, {
				variant: "primary",
				"data-action": "open-submitted-job",
				onClick: n,
				children: B(e, "portal.upload.state.openNow")
			})
		})]
	}) : t.status === "DUPLICATE_FOUND" && t.existingJobId !== null ? /* @__PURE__ */ (0, H.jsx)(W, {
		title: B(e, "portal.upload.state.duplicate"),
		children: /* @__PURE__ */ (0, H.jsxs)("div", {
			className: "p-upload-duplicate-card",
			children: [/* @__PURE__ */ (0, H.jsx)("p", { children: B(e, "portal.upload.state.jobId", { jobId: t.existingJobId }) }), /* @__PURE__ */ (0, H.jsxs)("div", {
				className: "p-upload-state-actions",
				children: [/* @__PURE__ */ (0, H.jsx)(U, {
					variant: "primary",
					"data-action": "open-existing-job",
					onClick: r,
					children: B(e, "portal.upload.state.openExisting")
				}), /* @__PURE__ */ (0, H.jsx)(U, {
					"data-action": "choose-another-file",
					onClick: i,
					children: B(e, "portal.upload.state.chooseAnother")
				})]
			})]
		})
	}) : t.status === "UPLOAD_FAILED" && t.failure !== null ? /* @__PURE__ */ (0, H.jsxs)(hi, {
		tone: "error",
		title: B(e, "portal.upload.state.failed"),
		children: [t.failure.message, t.failure.traceId === void 0 || t.failure.traceId === "" ? null : /* @__PURE__ */ (0, H.jsx)("span", {
			className: "p-upload-state-detail",
			children: B(e, "portal.upload.state.reference", { reference: t.failure.traceId })
		})]
	}) : t.status === "SUBMISSION_UNKNOWN" ? /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "p-upload-terminal-state",
		children: [/* @__PURE__ */ (0, H.jsx)(hi, {
			tone: "warning",
			title: B(e, "portal.upload.state.unknown"),
			children: B(e, "portal.upload.state.unknownBody")
		}), /* @__PURE__ */ (0, H.jsx)("div", {
			className: "p-upload-terminal-action",
			children: /* @__PURE__ */ (0, H.jsx)(U, {
				variant: "primary",
				"data-action": "go-dashboard",
				onClick: a,
				children: B(e, "portal.upload.state.goDashboard")
			})
		})]
	}) : null;
}
//#endregion
//#region src/views/upload/UploadSummary.tsx
function Fo({ locale: e, file: t, format: n, sourceSystem: r, reason: i }) {
	let a = B(e, "portal.upload.summary.empty"), o = r === "" ? a : B(e, `upload.sourceSystem.option.${r}`);
	return /* @__PURE__ */ (0, H.jsx)(W, {
		title: B(e, "portal.upload.summary.title"),
		children: /* @__PURE__ */ (0, H.jsxs)("dl", {
			className: "p-upload-summary-list",
			children: [
				/* @__PURE__ */ (0, H.jsxs)("div", {
					className: "p-upload-summary-row",
					children: [/* @__PURE__ */ (0, H.jsx)("dt", { children: B(e, "portal.upload.summary.file") }), /* @__PURE__ */ (0, H.jsx)("dd", { children: t?.name ?? a })]
				}),
				/* @__PURE__ */ (0, H.jsxs)("div", {
					className: "p-upload-summary-row",
					children: [/* @__PURE__ */ (0, H.jsx)("dt", { children: B(e, "portal.upload.summary.size") }), /* @__PURE__ */ (0, H.jsx)("dd", { children: t === null ? a : Zt(t.size) })]
				}),
				/* @__PURE__ */ (0, H.jsxs)("div", {
					className: "p-upload-summary-row",
					children: [/* @__PURE__ */ (0, H.jsx)("dt", { children: B(e, "portal.upload.summary.format") }), /* @__PURE__ */ (0, H.jsx)("dd", { children: n?.toUpperCase() ?? a })]
				}),
				/* @__PURE__ */ (0, H.jsxs)("div", {
					className: "p-upload-summary-row",
					children: [/* @__PURE__ */ (0, H.jsx)("dt", { children: B(e, "portal.upload.summary.source") }), /* @__PURE__ */ (0, H.jsx)("dd", { children: o })]
				}),
				/* @__PURE__ */ (0, H.jsxs)("div", {
					className: "p-upload-summary-row",
					children: [/* @__PURE__ */ (0, H.jsx)("dt", { children: B(e, "portal.upload.summary.reason") }), /* @__PURE__ */ (0, H.jsx)("dd", { children: B(e, "portal.upload.summary.reasonCount", { count: i.length }) })]
				})
			]
		})
	});
}
//#endregion
//#region src/views/upload/upload-reducer.ts
var Io = {
	status: "LOADING_CONFIG",
	limits: null,
	progress: null,
	response: null,
	failure: null,
	existingJobId: null
};
function Lo(e) {
	return {
		status: "READY",
		limits: e,
		progress: null,
		response: null,
		failure: null,
		existingJobId: null
	};
}
function Ro(e) {
	return e.status === "UPLOADING" || e.status === "FINALISING";
}
function zo(e, t) {
	switch (t.type) {
		case "CONFIG_LOADED": return e.status === "LOADING_CONFIG" ? Lo(t.limits) : e;
		case "CONFIG_FAILED": return e.status === "LOADING_CONFIG" ? {
			...Io,
			status: "CONFIG_ERROR",
			failure: { message: t.message }
		} : e;
		case "RETRY_CONFIG": return e.status === "CONFIG_ERROR" ? Io : e;
		case "SUBMIT": return e.status === "READY" || e.status === "UPLOAD_FAILED" ? {
			...e,
			status: "UPLOADING",
			progress: null,
			response: null,
			failure: null,
			existingJobId: null
		} : e;
		case "UPLOAD_PROGRESS": return e.status === "UPLOADING" ? {
			...e,
			status: t.progress.percent >= 100 ? "FINALISING" : "UPLOADING",
			progress: t.progress
		} : e;
		case "UPLOAD_SUCCEEDED": return Ro(e) ? {
			...e,
			status: "SUBMITTED",
			progress: null,
			response: t.response
		} : e;
		case "UPLOAD_REJECTED": return Ro(e) ? {
			...e,
			status: "UPLOAD_FAILED",
			progress: null,
			failure: t.failure
		} : e;
		case "DUPLICATE_FOUND": return Ro(e) ? {
			...e,
			status: "DUPLICATE_FOUND",
			progress: null,
			failure: { message: t.message },
			existingJobId: t.existingJobId
		} : e;
		case "SUBMISSION_UNCONFIRMED": return Ro(e) ? {
			...e,
			status: "SUBMISSION_UNKNOWN",
			progress: null,
			failure: null
		} : e;
		case "SESSION_EXPIRED": return Ro(e) ? Lo(e.limits) : e;
		case "RESET": return e.status === "SUBMITTED" || e.status === "UPLOAD_FAILED" || e.status === "DUPLICATE_FOUND" || e.status === "SUBMISSION_UNKNOWN" ? Lo(e.limits) : e;
	}
}
//#endregion
//#region src/views/upload/useUploadConfig.ts
var Bo = [{
	format: "xlsx",
	maxBytes: 20971520,
	maxRows: 5e4
}, {
	format: "csv",
	maxBytes: 157286400,
	maxRows: 5e5
}];
function Vo({ dispatch: e }) {
	return (0, c.useEffect)(() => {
		e({
			type: "CONFIG_LOADED",
			limits: Bo
		});
	}, [e]), { retry: (0, c.useCallback)(() => {
		e({ type: "RETRY_CONFIG" }), e({
			type: "CONFIG_LOADED",
			limits: Bo
		});
	}, [e]) };
}
//#endregion
//#region src/views/upload/useUploadSubmission.ts
function Ho({ client: e, locale: t, dispatch: n, onSubmitted: r }) {
	let i = (0, c.useRef)(null), a = (0, c.useRef)(!0);
	return (0, c.useEffect)(() => (a.current = !0, () => {
		a.current = !1, i.current?.abort(), i.current = null;
	}), []), { submit: (0, c.useCallback)((o, s, c) => {
		if (i.current !== null) return;
		let l = new AbortController();
		i.current = l, n({ type: "SUBMIT" });
		let u = () => a.current && !l.signal.aborted && i.current === l;
		e.createBulkJobWithProgress(o, s, c, {
			signal: l.signal,
			onProgress: (e) => {
				u() && n({
					type: "UPLOAD_PROGRESS",
					progress: e
				});
			}
		}).then((e) => {
			u() && (i.current = null, n({
				type: "UPLOAD_SUCCEEDED",
				response: e
			}), r(e));
		}).catch((e) => {
			if (u()) {
				if (i.current = null, e instanceof R && e.status === 401) {
					n({ type: "SESSION_EXPIRED" });
					return;
				}
				if (e instanceof R && e.status >= 400 && e.status < 500) {
					let r = Uo(e, t), i = e.envelope.params?.existingJobId;
					if (e.envelope.code === "DUPLICATE_UPLOAD" && typeof i == "string" && i !== "") {
						n({
							type: "DUPLICATE_FOUND",
							existingJobId: i,
							message: r
						});
						return;
					}
					n({
						type: "UPLOAD_REJECTED",
						failure: {
							message: r,
							traceId: e.envelope.traceId
						}
					});
					return;
				}
				n({ type: "SUBMISSION_UNCONFIRMED" });
			}
		});
	}, [
		e,
		n,
		t,
		r
	]) };
}
function Uo(e, t) {
	return Yt(t, {
		code: e.envelope.code,
		message: e.envelope.message,
		params: Wo(e)
	});
}
function Wo(e) {
	let t = {};
	for (let [n, r] of Object.entries(e.envelope.params ?? {})) (typeof r == "string" || typeof r == "number" || r === void 0) && (t[n] = r);
	return e.envelope.code === "FILE_TOO_LARGE" && (t.actualBytes = Go(e.envelope.params?.actualBytes, Zt), t.maxBytes = Go(e.envelope.params?.maxBytes, Zt)), e.envelope.code === "TOO_MANY_ROWS" && (t.maxRows = Go(e.envelope.params?.maxRows, V)), t;
}
function Go(e, t) {
	return typeof e == "number" && Number.isFinite(e) && e >= 0 ? t(e) : void 0;
}
//#endregion
//#region src/views/upload/UploadPage.tsx
var Ko = {
	file: null,
	source: null,
	reason: null
};
function qo(e) {
	if (e === null) return null;
	let t = e.name.lastIndexOf("."), n = t === -1 ? "" : e.name.slice(t).toLowerCase();
	return n === ".csv" ? "csv" : n === ".xlsx" ? "xlsx" : null;
}
function Jo(e, t) {
	return t === null ? null : e.find((e) => e.format === t) ?? null;
}
function Yo({ client: e, locale: t, navigate: n, onDirtyChange: r, onBusyChange: i, onBulkSubmitted: a }) {
	let [o, s] = (0, c.useReducer)(zo, Io), [l, u] = (0, c.useState)(null), [d, f] = (0, c.useState)(""), [p, m] = (0, c.useState)(""), [h, g] = (0, c.useState)(Ko), _ = (0, c.useRef)(null), v = (0, c.useRef)(null), { retry: y } = Vo({
		client: e,
		locale: t,
		dispatch: s
	}), { submit: b } = Ho({
		client: e,
		locale: t,
		dispatch: s,
		onSubmitted: a
	}), x = qo(l), S = o.limits ?? [], C = o.status === "UPLOADING" || o.status === "FINALISING", w = o.status === "READY" || o.status === "UPLOAD_FAILED";
	function T(e) {
		if (e === null) return B(t, "portal.upload.validation.fileRequired");
		let n = qo(e);
		if (n === null) return B(t, "portal.upload.validation.fileType");
		let r = Jo(S, n);
		return r !== null && e.size > r.maxBytes ? B(t, "portal.upload.validation.fileSize", { maxBytes: Zt(r.maxBytes) }) : null;
	}
	function E(e) {
		return e === "" || !sr.includes(e) ? B(t, "portal.upload.validation.sourceRequired") : null;
	}
	function D(e) {
		return e.trim() === "" ? B(t, "portal.upload.validation.reasonRequired") : e.length > 500 ? B(t, "portal.upload.validation.reasonTooLong") : null;
	}
	let O = w && T(l) === null && E(d) === null && D(p) === null;
	function k(e) {
		if (e.file !== null) {
			_.current?.focus();
			return;
		}
		if (e.source !== null) {
			v.current?.querySelector("#p-upload-source")?.focus();
			return;
		}
		e.reason !== null && v.current?.querySelector("#p-upload-reason")?.focus();
	}
	function A(e) {
		if (e.preventDefault(), !w) return;
		let t = {
			file: T(l),
			source: E(d),
			reason: D(p)
		};
		if (g(t), t.file !== null || t.source !== null || t.reason !== null) {
			k(t);
			return;
		}
		l !== null && d !== "" && b(l, p.trim(), d);
	}
	function ee(e) {
		n({
			page: "job-details",
			params: {
				jobId: e,
				tab: "overview"
			}
		});
	}
	(0, c.useEffect)(() => {
		if (o.status !== "SUBMITTED" || o.response === null) return;
		let e = o.response.jobId, t = setTimeout(() => {
			ee(e);
		}, 1500);
		return () => {
			clearTimeout(t);
		};
	}, [
		n,
		o.response,
		o.status
	]), (0, c.useEffect)(() => {
		(o.status === "SUBMITTED" || o.status === "SUBMISSION_UNKNOWN") && (u(null), f(""), m(""), g(Ko));
	}, [o.status]);
	let j = o.status !== "DUPLICATE_FOUND" && (l !== null || d !== "" || p !== "");
	(0, c.useEffect)(() => {
		r(j);
	}, [j, r]), (0, c.useEffect)(() => {
		i(C);
	}, [C, i]);
	let te = o.status === "SUBMITTED" || o.status === "DUPLICATE_FOUND" || o.status === "SUBMISSION_UNKNOWN";
	return /* @__PURE__ */ (0, H.jsxs)("section", {
		className: "p-upload-page",
		children: [/* @__PURE__ */ (0, H.jsx)(xi, {
			title: B(t, "portal.upload.title"),
			subtitle: B(t, "portal.upload.subtitle")
		}), o.status === "LOADING_CONFIG" ? /* @__PURE__ */ (0, H.jsx)(W, { children: /* @__PURE__ */ (0, H.jsx)(bi, { label: B(t, "portal.upload.config.loading") }) }) : o.status === "CONFIG_ERROR" ? /* @__PURE__ */ (0, H.jsx)(W, { children: /* @__PURE__ */ (0, H.jsx)(li, {
			locale: t,
			message: o.failure?.message ?? B(t, "portal.upload.config.error"),
			onRetry: y
		}) }) : te ? /* @__PURE__ */ (0, H.jsx)(Po, {
			locale: t,
			state: o,
			onOpenSubmittedJob: () => {
				o.response !== null && ee(o.response.jobId);
			},
			onOpenExistingJob: () => {
				o.existingJobId !== null && ee(o.existingJobId);
			},
			onChooseAnotherFile: () => {
				u(null), g(Ko), s({ type: "RESET" });
			},
			onGoDashboard: () => {
				n({ page: "dashboard" });
			}
		}) : /* @__PURE__ */ (0, H.jsxs)("form", {
			ref: v,
			className: "p-upload-form",
			noValidate: !0,
			onSubmit: A,
			children: [/* @__PURE__ */ (0, H.jsxs)(W, {
				title: B(t, "portal.upload.form.title"),
				children: [/* @__PURE__ */ (0, H.jsx)(Mo, {
					locale: t,
					file: l,
					format: x,
					limits: S,
					error: h.file,
					disabled: C,
					controlRef: _,
					onChoose: (e) => {
						if (C) return;
						let t = T(e);
						u(qo(e) === null ? null : e), g((e) => ({
							...e,
							file: t
						}));
					},
					onRemove: () => {
						u(null), g((e) => ({
							...e,
							file: null
						}));
					}
				}), /* @__PURE__ */ (0, H.jsx)(No, {
					locale: t,
					sourceSystem: d,
					reason: p,
					sourceError: h.source,
					reasonError: h.reason,
					disabled: C,
					onSourceChange: (e) => {
						f(e), g((e) => ({
							...e,
							source: null
						}));
					},
					onReasonChange: (e) => {
						m(e), g((e) => ({
							...e,
							reason: null
						}));
					}
				})]
			}), /* @__PURE__ */ (0, H.jsxs)("aside", {
				className: "p-upload-summary-column",
				children: [
					/* @__PURE__ */ (0, H.jsx)(Fo, {
						locale: t,
						file: l,
						format: x,
						sourceSystem: d,
						reason: p
					}),
					/* @__PURE__ */ (0, H.jsx)(Po, {
						locale: t,
						state: o,
						onOpenSubmittedJob: () => {},
						onOpenExistingJob: () => {},
						onChooseAnotherFile: () => {},
						onGoDashboard: () => {
							n({ page: "dashboard" });
						}
					}),
					/* @__PURE__ */ (0, H.jsx)("div", {
						className: "p-upload-submit",
						children: /* @__PURE__ */ (0, H.jsx)(U, {
							type: "submit",
							variant: "primary",
							"data-action": "submit-upload",
							disabled: !O || C,
							busy: C,
							children: B(t, "portal.upload.submit")
						})
					})
				]
			})]
		})]
	});
}
var Xo = Object.freeze([
	{
		key: "dashboard.view",
		category: "PAGE",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 10,
		requires: []
	},
	{
		key: "upload.view",
		category: "PAGE",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 20,
		requires: [["dashboard.view"]]
	},
	{
		key: "upload.create",
		category: "ACTION",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 30,
		requires: [["upload.view"]]
	},
	{
		key: "job.view",
		category: "PAGE",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 40,
		requires: [["dashboard.view"]]
	},
	{
		key: "job.view-record",
		category: "ACTION",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 50,
		requires: [["job.view"], [
			"job.read.own",
			"job.read.platform",
			"job.read.all"
		]]
	},
	{
		key: "job.download-report",
		category: "ACTION",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 60,
		requires: [
			["job.view"],
			["job.view-record"],
			[
				"job.read.own",
				"job.read.platform",
				"job.read.all"
			]
		]
	},
	{
		key: "job.read.own",
		category: "DATA_SCOPE",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 70,
		requires: []
	},
	{
		key: "job.read.platform",
		category: "DATA_SCOPE",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 80,
		requires: []
	},
	{
		key: "job.read.all",
		category: "DATA_SCOPE",
		status: "ACTIVE",
		assignable: !0,
		protected: !0,
		displayOrder: 90,
		requires: []
	},
	{
		key: "correction.view",
		category: "ACTION",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 100,
		requires: [
			["job.view"],
			["job.view-record"],
			[
				"job.read.own",
				"job.read.platform",
				"job.read.all"
			]
		]
	},
	{
		key: "correction.edit",
		category: "ACTION",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 110,
		requires: [
			["correction.view"],
			["job.view"],
			[
				"job.read.own",
				"job.read.platform",
				"job.read.all"
			]
		]
	},
	{
		key: "correction.delete",
		category: "ACTION",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 120,
		requires: [
			["correction.view"],
			["job.view"],
			[
				"job.read.own",
				"job.read.platform",
				"job.read.all"
			]
		]
	},
	{
		key: "correction.restore",
		category: "ACTION",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 130,
		requires: [
			["correction.view"],
			["job.view"],
			[
				"job.read.own",
				"job.read.platform",
				"job.read.all"
			]
		]
	},
	{
		key: "correction.submit",
		category: "ACTION",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 140,
		requires: [
			["correction.view"],
			["job.view"],
			[
				"job.read.own",
				"job.read.platform",
				"job.read.all"
			]
		]
	},
	{
		key: "audit.view",
		category: "PAGE",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 150,
		requires: [["dashboard.view"]]
	},
	{
		key: "audit.read.platform",
		category: "DATA_SCOPE",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 160,
		requires: [["audit.view"]]
	},
	{
		key: "audit.read.all",
		category: "DATA_SCOPE",
		status: "ACTIVE",
		assignable: !0,
		protected: !0,
		displayOrder: 170,
		requires: [["audit.view"]]
	},
	{
		key: "audit.security.view",
		category: "ACTION",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 180,
		requires: [["audit.view"], ["audit.read.platform", "audit.read.all"]]
	},
	{
		key: "audit.export",
		category: "ACTION",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 190,
		requires: [["audit.view"], ["audit.read.platform", "audit.read.all"]]
	},
	{
		key: "rules.view",
		category: "PAGE",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 200,
		requires: [["dashboard.view"]]
	},
	{
		key: "platform.view",
		category: "ADMINISTRATION",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 210,
		requires: [["rules.view"]]
	},
	{
		key: "platform.manage",
		category: "ADMINISTRATION",
		status: "ACTIVE",
		assignable: !0,
		protected: !0,
		displayOrder: 220,
		requires: [["platform.view"]]
	},
	{
		key: "user.view",
		category: "ADMINISTRATION",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 230,
		requires: [["rules.view"]]
	},
	{
		key: "user.manage",
		category: "ADMINISTRATION",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 240,
		requires: [["user.view"]]
	},
	{
		key: "group.view",
		category: "ADMINISTRATION",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 250,
		requires: [["rules.view"]]
	},
	{
		key: "group.manage",
		category: "ADMINISTRATION",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 260,
		requires: [["group.view"]]
	},
	{
		key: "permission.catalog.view",
		category: "ADMINISTRATION",
		status: "ACTIVE",
		assignable: !0,
		protected: !1,
		displayOrder: 270,
		requires: [["rules.view"]]
	}
].map((e) => {
	let t = e.requires;
	return Object.freeze({
		...e,
		requires: Object.freeze(t.map((e) => Object.freeze([...e])))
	});
})), Zo = Object.freeze([
	Object.freeze({
		page: "dashboard",
		permission: "dashboard.view",
		navigation: !0
	}),
	Object.freeze({
		page: "upload",
		permission: "upload.view",
		navigation: !0
	}),
	Object.freeze({
		page: "audit-history",
		permission: "audit.view",
		navigation: !0
	}),
	Object.freeze({
		page: "rules-setting",
		permission: "rules.view",
		navigation: !0
	}),
	Object.freeze({
		page: "job-details",
		permission: "job.view",
		navigation: !1
	})
]), Qo = Object.freeze([
	{
		page: "dashboard",
		navLabelKey: "portal.shell.nav.dashboard",
		nextPhase: !1,
		component: Ia
	},
	{
		page: "upload",
		navLabelKey: "portal.shell.nav.upload",
		nextPhase: !1,
		component: Yo
	},
	{
		page: "audit-history",
		navLabelKey: "portal.shell.nav.auditHistory",
		nextPhase: !1,
		component: Ki
	},
	{
		page: "rules-setting",
		navLabelKey: "portal.shell.nav.rulesSetting",
		nextPhase: !0,
		component: jo
	},
	{
		page: "job-details",
		navLabelKey: null,
		nextPhase: !1,
		component: Oo
	}
]), $o = Object.freeze(Qo.filter((e) => e.navLabelKey !== null).map((e) => e.page));
function es(e) {
	let t = Qo.find((t) => t.page === e);
	if (t === void 0) throw Error(`No module is registered for page ${e}`);
	return t;
}
//#endregion
//#region src/app/ModuleNavigation.tsx
function ts({ locale: e, currentPage: t, onNavigate: n, allowedPages: r }) {
	let i = t === "job-details" ? "dashboard" : t;
	return /* @__PURE__ */ (0, H.jsx)("nav", {
		className: "p-app-navigation",
		"aria-label": B(e, "portal.app.navigationLabel"),
		children: $o.filter((e) => r === void 0 || r.includes(e)).map((t) => {
			let a = es(t), o = a.navLabelKey === null ? t : B(e, a.navLabelKey);
			return /* @__PURE__ */ (0, H.jsxs)("button", {
				type: "button",
				className: "p-app-nav-button",
				"aria-current": t === i ? "page" : void 0,
				onClick: () => {
					n(t);
				},
				children: [/* @__PURE__ */ (0, H.jsx)("span", {
					className: "p-app-nav-label",
					children: o
				}), a.nextPhase && r === void 0 ? /* @__PURE__ */ (0, H.jsx)("span", {
					className: "p-app-nav-phase",
					children: B(e, "portal.app.nextPhaseBadge")
				}) : null]
			}, t);
		})
	});
}
//#endregion
//#region src/app/PortalHeader.tsx
function ns({ locale: e, mode: t, currentPage: n, onNavigate: r, accountLabel: i, onLogout: a, persistedContext: o, allowedPages: s }) {
	let c = t === "standalone" && i !== void 0 && a !== void 0;
	return /* @__PURE__ */ (0, H.jsx)("header", {
		className: "p-app-header",
		children: /* @__PURE__ */ (0, H.jsxs)("div", {
			className: "p-app-header-inner",
			children: [
				/* @__PURE__ */ (0, H.jsx)("strong", {
					className: "p-app-brand",
					children: "UAM"
				}),
				t === "standalone" ? /* @__PURE__ */ (0, H.jsx)("span", {
					className: "p-app-demo-badge",
					children: B(e, "portal.app.demoBadge")
				}) : null,
				/* @__PURE__ */ (0, H.jsx)(ts, {
					locale: e,
					currentPage: n,
					onNavigate: r,
					...s === void 0 ? {} : { allowedPages: s }
				}),
				o === void 0 ? c ? /* @__PURE__ */ (0, H.jsxs)("div", {
					className: "p-app-account",
					children: [/* @__PURE__ */ (0, H.jsx)("span", {
						className: "p-app-account-label",
						children: i
					}), /* @__PURE__ */ (0, H.jsx)(U, {
						size: "sm",
						onClick: a,
						children: B(e, "portal.app.logout")
					})]
				}) : null : /* @__PURE__ */ (0, H.jsxs)("div", {
					className: "p-app-account",
					children: [
						/* @__PURE__ */ (0, H.jsx)("span", {
							className: "p-app-account-label",
							children: o.identity.displayName
						}),
						/* @__PURE__ */ (0, H.jsx)("span", {
							className: "p-auth-platform-label",
							children: o.identity.sourcePlatform.displayName
						}),
						t === "standalone" && a !== void 0 ? /* @__PURE__ */ (0, H.jsx)(U, {
							size: "sm",
							onClick: a,
							children: B(e, "persisted.session.logout")
						}) : null
					]
				})
			]
		})
	});
}
//#endregion
//#region src/app/AppShell.tsx
function rs({ locale: e, mode: t, currentPage: n, onNavigate: r, accountLabel: i, onLogout: a, leavePending: o, onConfirmLeave: s, onCancelLeave: c, busyNotice: l, onDismissBusyNotice: u, belowMinimum: d, children: f, persisted: p }) {
	let m = p === void 0 || p.protectedContentAllowed && !d;
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "p-app-shell",
		lang: e,
		"data-mode": t,
		"data-composition": p === void 0 ? void 0 : "persisted",
		children: [
			/* @__PURE__ */ (0, H.jsx)(ns, {
				locale: e,
				mode: t,
				currentPage: n,
				onNavigate: r,
				...i === void 0 ? {} : { accountLabel: i },
				...a === void 0 ? {} : { onLogout: a },
				...p === void 0 ? {} : {
					persistedContext: p.context,
					allowedPages: p.pages
				}
			}),
			/* @__PURE__ */ (0, H.jsxs)("main", {
				className: "p-app-main",
				children: [
					l ? /* @__PURE__ */ (0, H.jsx)("div", {
						className: "p-app-notice",
						children: /* @__PURE__ */ (0, H.jsx)(hi, {
							tone: "warning",
							actionLabel: B(e, "portal.app.dismiss"),
							onAction: u,
							children: B(e, "portal.app.busyNotice")
						})
					}) : null,
					d ? /* @__PURE__ */ (0, H.jsx)("section", {
						className: "p-app-minimum",
						role: "status",
						"aria-live": "polite",
						children: /* @__PURE__ */ (0, H.jsxs)("div", {
							className: "p-app-minimum-card",
							children: [/* @__PURE__ */ (0, H.jsx)("h1", {
								className: "p-app-minimum-title",
								children: B(e, "portal.app.minimumTitle")
							}), /* @__PURE__ */ (0, H.jsx)("p", {
								className: "p-app-minimum-description",
								children: B(e, p === void 0 ? "portal.app.minimumDescription" : "persisted.container.minimumDescription")
							})]
						})
					}) : null,
					/* @__PURE__ */ (0, H.jsx)("div", {
						className: "p-app-content",
						hidden: d,
						children: m ? f : null
					})
				]
			}),
			/* @__PURE__ */ (0, H.jsx)(ai, {
				open: o && m,
				title: B(e, "portal.app.leaveTitle"),
				description: B(e, "portal.app.leaveDescription"),
				confirmLabel: B(e, "portal.app.leaveConfirm"),
				cancelLabel: B(e, "portal.app.leaveCancel"),
				onConfirm: s,
				onCancel: c
			})
		]
	});
}
//#endregion
//#region src/app/access-policy.ts
function is(e, t) {
	let n = Zo.find((t) => t.page === e);
	return n !== void 0 && t.authorization.permissions.includes(n.permission) && (e !== "dashboard" && e !== "job-details" || t.authorization.jobScope !== null);
}
function as(e) {
	return Object.freeze(Zo.filter((t) => t.navigation && is(t.page, e)).map((e) => e.page));
}
function os(e) {
	let t = as(e)[0];
	return t === void 0 ? null : Object.freeze({ page: t });
}
//#endregion
//#region src/app/useContainerSize.ts
var ss = Object.freeze({
	width: 960,
	height: 560
}), cs = Object.freeze({
	width: 1024,
	height: 640
});
function ls(e, t) {
	let n = t ?? ss;
	return t !== void 0 && (!Number.isFinite(e.width) || !Number.isFinite(e.height)) || e.width < n.width || e.height < n.height;
}
function us(e) {
	let [t, n] = (0, c.useState)(null);
	return (0, c.useLayoutEffect)(() => {
		if (n(null), e === null || typeof ResizeObserver > "u") return;
		let t = new ResizeObserver((e) => {
			let t = e[0];
			if (t === void 0) return;
			let r = {
				width: t.contentRect.width,
				height: t.contentRect.height
			};
			n((e) => e?.width === r.width && e.height === r.height ? e : r);
		});
		return t.observe(e), () => {
			t.disconnect();
		};
	}, [e]), t;
}
//#endregion
//#region src/app/PortalApp.tsx
function ds(e) {
	return "kind" in e ? /* @__PURE__ */ (0, H.jsx)(ps, { ...e }) : /* @__PURE__ */ (0, H.jsx)(fs, { ...e });
}
function fs({ authMode: e, connectionIssue: t, moduleSessionKey: n, status: r, demoAccounts: i, signingInDemoAccountId: a, standaloneNotice: o, containerElement: s, accountLabel: c, leavePending: l, busyNotice: u, onSelectDemoAccount: d, onNavigatePage: f, onConfirmLeave: p, onCancelLeave: m, onDismissBusyNotice: h, onRetryConnection: g, onReturnToDemoLogin: _, ...v }) {
	let { locale: y, target: b } = v, x = us(s), S = x !== null && ls(x), C = es(b.page).component, w = e === "standalone" && t === void 0 && r !== "ready" && r !== "renewal-failed";
	return /* @__PURE__ */ (0, H.jsxs)("div", {
		className: "p-root",
		lang: y,
		"data-state": r,
		"data-page": b.page,
		children: [w ? /* @__PURE__ */ (0, H.jsx)(Pi, {
			locale: y,
			accounts: i,
			signingInAccountId: a,
			notice: o,
			onSelect: d
		}) : r === "ready" || r === "renewal-failed" ? /* @__PURE__ */ (0, H.jsx)(rs, {
			locale: y,
			mode: e,
			currentPage: b.page,
			onNavigate: f,
			...e !== "standalone" || c === void 0 ? {} : { accountLabel: c },
			...e === "standalone" ? { onLogout: _ } : {},
			leavePending: l,
			onConfirmLeave: p,
			onCancelLeave: m,
			busyNotice: u,
			onDismissBusyNotice: h,
			belowMinimum: S,
			children: /* @__PURE__ */ (0, H.jsx)(C, { ...v }, n)
		}) : null, t === void 0 ? w || r === "ready" || r === "renewal-failed" ? null : /* @__PURE__ */ (0, H.jsx)(ms, {
			authMode: e,
			locale: y,
			status: r
		}) : /* @__PURE__ */ (0, H.jsx)(Xr, {
			authMode: e,
			issue: t,
			locale: y,
			onRetry: g,
			onReturnToDemoLogin: _
		})]
	});
}
function ps(e) {
	let { snapshot: t, locale: n, mode: r, decision: i, target: a } = e, o = t.context, s = us(e.containerElement), l = s !== null && ls(s, cs), u = (0, c.useRef)(null), d = o !== null && [
		"authenticated",
		"refreshing",
		"idle-warning",
		"absolute-warning"
	].includes(t.phase) && i.kind === "allowed", f = s !== null && !l, p = d && f, m = (d && a !== null ? e.modules.find((e) => e.page === a.page) : void 0)?.component;
	(0, c.useLayoutEffect)(() => {
		u.current?.querySelector("h1")?.focus();
	}, [
		a?.page,
		a?.params?.jobId,
		i.kind,
		p
	]);
	let h = o === null ? null : os(o), g = t.phase === "access-changed" ? "changed" : i.kind === "no-access" ? "no-access" : i.kind === "denied" ? "denied" : "module-not-connected";
	return /* @__PURE__ */ (0, H.jsx)("div", {
		className: "p-root",
		lang: n,
		"data-state": t.phase,
		"data-page": a?.page,
		children: o === null ? t.issue === null ? r === "standalone" ? /* @__PURE__ */ (0, H.jsx)(Pi, {
			locale: n,
			accounts: e.demoAccounts,
			signingInAccountId: t.phase === "exchanging" ? e.demoAccounts?.[0]?.id ?? null : null,
			notice: t.sessionEpoch > 1 ? "session-ended" : null,
			onSelect: e.onSelectDemoAccount
		}) : /* @__PURE__ */ (0, H.jsx)("p", {
			className: "p-shell-status",
			role: "status",
			children: B(n, "portal.shell.connecting")
		}) : /* @__PURE__ */ (0, H.jsx)(Xr, {
			authMode: r,
			issue: Zr(t.issue),
			locale: n,
			onRetry: e.onRetry,
			onReturnToDemoLogin: e.onSwitchAccount
		}) : /* @__PURE__ */ (0, H.jsxs)(H.Fragment, { children: [
			r === "standalone" ? /* @__PURE__ */ (0, H.jsx)("div", {
				className: "p-auth-account-controls",
				children: /* @__PURE__ */ (0, H.jsx)(U, {
					size: "sm",
					onClick: e.onSwitchAccount,
					children: B(n, "persisted.session.switchAccount")
				})
			}) : null,
			/* @__PURE__ */ (0, H.jsx)(rs, {
				locale: n,
				mode: r,
				currentPage: a?.page ?? "dashboard",
				onNavigate: (t) => {
					e.onNavigate({ page: t });
				},
				...r === "standalone" ? { onLogout: e.onLogout } : {},
				persisted: {
					context: o,
					pages: e.pages,
					protectedContentAllowed: p
				},
				leavePending: e.leavePending,
				busyNotice: e.busyNotice,
				onConfirmLeave: e.onConfirmLeave,
				onCancelLeave: e.onCancelLeave,
				onDismissBusyNotice: e.onDismissBusyNotice,
				belowMinimum: l,
				children: /* @__PURE__ */ (0, H.jsx)("div", {
					ref: u,
					children: p && m !== void 0 && a !== null ? /* @__PURE__ */ (0, H.jsx)(m, {
						api: e.api,
						context: o,
						snapshot: t,
						target: a,
						locale: n,
						resources: e.resources,
						navigate: e.onNavigate,
						onDirtyChange: e.onDirtyChange,
						onBusyChange: e.onBusyChange
					}) : null
				})
			}),
			!d || m === void 0 ? /* @__PURE__ */ (0, H.jsx)(ni, {
				kind: g,
				fallback: h,
				locale: n,
				onBack: e.onNavigate
			}) : null,
			s === null ? /* @__PURE__ */ (0, H.jsx)("p", {
				className: "p-app-measuring",
				role: "status",
				children: B(n, "persisted.container.measuring")
			}) : null,
			f ? /* @__PURE__ */ (0, H.jsx)(ri, {
				snapshot: t,
				locale: n,
				onContinue: e.onContinue,
				onLogout: e.onLogout,
				onReauthenticate: e.onReauthenticate
			}) : null
		] })
	});
}
function ms({ authMode: e, locale: t, status: n }) {
	switch (n) {
		case "awaiting-token":
		case "exchanging": return /* @__PURE__ */ (0, H.jsx)("p", {
			className: "p-shell-status",
			role: "status",
			children: B(t, "portal.shell.connecting")
		});
		case "failed": return /* @__PURE__ */ (0, H.jsx)("p", {
			className: "p-shell-status",
			role: "alert",
			children: B(t, "portal.shell.connectionFailed")
		});
		case "expired": return /* @__PURE__ */ (0, H.jsx)("p", {
			className: "p-shell-status",
			role: "alert",
			children: B(t, e === "standalone" ? "portal.auth.sessionEnded" : "portal.shell.sessionEnded")
		});
		case "idle":
		case "ready":
		case "renewal-failed": return null;
	}
}
new Set(Xo.map((e) => e.key));
//#endregion
//#region src/auth/session-transport.ts
function hs() {
	let e = [], t = /* @__PURE__ */ new Set();
	return Object.freeze({
		offer(n) {
			return n.trim() === "" || t.has(n) ? !1 : (t.add(n), e.push(n), !0);
		},
		drain(t) {
			let n = e;
			e = [];
			for (let e of n) t(e);
		},
		clear() {
			e = [], t.clear();
		}
	});
}
//#endregion
//#region src/auth/demo-accounts.ts
var gs = /^[a-z0-9-]{1,40}$/;
function _s(e) {
	return typeof e == "object" && !!e && !Array.isArray(e);
}
function vs(e) {
	if (!Array.isArray(e)) return Object.freeze([]);
	let t = [], n = /* @__PURE__ */ new Set();
	for (let r of e) {
		if (!_s(r)) continue;
		let { id: e, label: i, description: a } = r;
		typeof e != "string" || !gs.test(e) || typeof i != "string" || i.length < 1 || i.length > 60 || i.trim() === "" || typeof a != "string" || a.length > 160 || n.has(e) || (n.add(e), t.push(Object.freeze({
			id: e,
			label: i,
			description: a
		})));
	}
	return Object.freeze(t);
}
//#endregion
//#region src/auth/session-coordinator.ts
var ys = 1e4, bs = class {
	#e;
	#t;
	#n;
	#r;
	#i;
	#a;
	#o = !1;
	#s = 0;
	#c;
	#l;
	#u;
	constructor(e) {
		this.#e = e.client, this.#t = e.onHostTokenRequested, this.#n = e.onHostTokenTimeout, this.#r = e.waitMs ?? ys, this.#i = e.setTimeout ?? globalThis.setTimeout.bind(globalThis), this.#a = e.clearTimeout ?? globalThis.clearTimeout.bind(globalThis);
	}
	get hasSession() {
		return this.#o;
	}
	requestInitial() {
		return this.#d("INITIAL");
	}
	requestRenewal() {
		return this.#o && this.#d("ACCESS_TOKEN_EXPIRED");
	}
	requestRecovery() {
		return this.#d("ACCESS_TOKEN_EXPIRED");
	}
	retry() {
		return this.#d("MANUAL_RETRY");
	}
	acceptHostToken(e) {
		if (this.#u !== void 0) return null;
		this.#f();
		let t = this.#o ? "renewal" : "exchange", n = this.#s, r = (t === "renewal" ? this.#e.renewSession(e) : this.#e.exchangeSession(e)).then((e) => {
			let r = n === this.#s && (t === "exchange" || this.#o);
			return r && (this.#o = !0), {
				session: e,
				accepted: r
			};
		}).finally(() => {
			this.#u === r && (this.#u = void 0);
		});
		return this.#u = r, {
			kind: t,
			result: r
		};
	}
	sessionExpired() {
		this.#s += 1, this.#o = !1, this.#f(), this.#u = void 0;
	}
	clear() {
		this.sessionExpired();
	}
	#d(e) {
		return this.#c !== void 0 || this.#u !== void 0 ? !1 : (this.#c = e, this.#l = this.#i(() => {
			this.#c === e && (this.#c = void 0, this.#l = void 0, this.#n(e, this.#o));
		}, this.#r), this.#t(e), !0);
	}
	#f() {
		this.#c = void 0, this.#l !== void 0 && (this.#a(this.#l), this.#l = void 0);
	}
}, xs = Object.freeze([
	["element/styles.css", Cr],
	["portal-ui/portal-ui.css", ":host{color:var(--p-color-ink);font-family:var(--p-font-family);font-size:var(--p-font-size-body);line-height:var(--p-line-height-body);background:var(--p-color-canvas);--p-color-ink-strong:#102d37;--p-color-ink:#173844;--p-color-muted:#627983;--p-color-subtle:#7a8d95;--p-color-line:#d5e0e4;--p-color-line-strong:#c2d0d6;--p-color-canvas:#eef3f4;--p-color-soft:#f7f9fa;--p-color-surface:#fff;--p-color-teal:#08777f;--p-color-teal-hover:#06656c;--p-color-teal-soft:#e8f5f5;--p-color-blue:#315f8b;--p-color-blue-soft:#edf4fa;--p-color-success:#216c50;--p-color-success-soft:#eaf6f0;--p-color-warning:#80540b;--p-color-warning-soft:#fff5df;--p-color-danger:#923838;--p-color-danger-soft:#fff1f1;--p-color-violet:#5d4f83;--p-color-violet-soft:#f3f0fa;--p-color-focus-ring:#08777f47;--p-color-shadow:#1b3d4817;--p-font-family:\"Segoe UI\", Arial, sans-serif;--p-font-size-caption:12px;--p-font-size-small:13px;--p-font-size-body:15px;--p-font-size-section-title:18px;--p-font-size-page-title:30px;--p-line-height-compact:1.2;--p-line-height-body:1.45;--p-font-weight-medium:600;--p-font-weight-semibold:700;--p-font-weight-bold:800;--p-space-1:4px;--p-space-2:8px;--p-space-3:12px;--p-space-4:16px;--p-space-5:20px;--p-space-6:24px;--p-space-8:32px;--p-space-10:40px;--p-radius-sm:6px;--p-radius-md:8px;--p-radius-lg:12px;--p-radius-xl:16px;--p-radius-pill:999px;--p-shadow-sm:0 2px 6px var(--p-color-shadow);--p-shadow-md:0 12px 34px var(--p-color-shadow);--p-shadow-lg:0 14px 38px var(--p-color-shadow);--p-focus-ring:0 0 0 3px var(--p-color-focus-ring)}.p-ui-button{justify-content:center;align-items:center;gap:var(--p-space-2);border:1px solid var(--p-color-line-strong);border-radius:var(--p-radius-md);min-height:42px;padding:0 var(--p-space-4);color:var(--p-color-ink);background:var(--p-color-surface);font:inherit;font-size:var(--p-font-size-small);font-weight:var(--p-font-weight-bold);cursor:pointer;display:inline-flex;position:relative}.p-ui-button[data-size=sm]{min-height:34px;padding:0 var(--p-space-3);font-size:var(--p-font-size-caption)}.p-ui-button[data-variant=primary]{border-color:var(--p-color-teal);color:var(--p-color-surface);background:var(--p-color-teal)}.p-ui-button[data-variant=ghost]{color:var(--p-color-teal);background:0 0;border-color:#0000}.p-ui-button[data-variant=danger]{border-color:var(--p-color-danger);color:var(--p-color-surface);background:var(--p-color-danger)}.p-ui-button:hover:not(:disabled){border-color:var(--p-color-teal)}.p-ui-button[data-variant=primary]:hover:not(:disabled){border-color:var(--p-color-teal-hover);background:var(--p-color-teal-hover)}.p-ui-button:disabled{color:var(--p-color-subtle);background:var(--p-color-soft);cursor:not-allowed;opacity:.72}.p-ui-button-label[data-busy=true]{opacity:0}.p-ui-button-spinner{border-radius:var(--p-radius-pill);border:2px solid;border-right-color:#0000;width:16px;height:16px;animation:.75s linear infinite p-ui-spin;position:absolute}.p-ui-card{border:1px solid var(--p-color-line);border-radius:var(--p-radius-lg);background:var(--p-color-surface);box-shadow:var(--p-shadow-sm);overflow:hidden}.p-ui-card-header{justify-content:space-between;align-items:center;gap:var(--p-space-4);min-height:60px;padding:var(--p-space-3) var(--p-space-5);border-bottom:1px solid var(--p-color-line);display:flex}.p-ui-card-title{color:var(--p-color-ink);font-size:var(--p-font-size-section-title);line-height:var(--p-line-height-compact);margin:0}.p-ui-card-actions{align-items:center;gap:var(--p-space-2);display:flex}.p-ui-card-body{padding:var(--p-space-5)}.p-ui-page-header{align-items:start;gap:var(--p-space-2) var(--p-space-5);margin-bottom:var(--p-space-5);grid-template-columns:minmax(0,1fr) auto;display:grid}.p-ui-page-header-copy{min-width:0}.p-ui-page-title{color:var(--p-color-ink);font-size:var(--p-font-size-page-title);letter-spacing:-.025em;margin:0;line-height:1.12}.p-ui-page-subtitle{max-width:720px;margin:var(--p-space-2) 0 0;color:var(--p-color-muted)}.p-ui-page-actions{justify-content:flex-end;align-items:center;gap:var(--p-space-2);display:flex}.p-ui-page-meta{color:var(--p-color-subtle);font-size:var(--p-font-size-caption);grid-column:1/-1}.p-ui-kpi-card{justify-content:space-between;align-items:flex-start;gap:var(--p-space-2);border:1px solid var(--p-color-line);border-top:4px solid var(--p-color-line-strong);border-radius:var(--p-radius-lg);min-width:0;min-height:104px;padding:var(--p-space-4);color:var(--p-color-ink);background:var(--p-color-surface);box-shadow:var(--p-shadow-sm);font:inherit;text-align:left;flex-direction:column;display:flex}.p-ui-kpi-card:is(button){cursor:pointer}.p-ui-kpi-card[data-tone=info]{border-top-color:var(--p-color-blue)}.p-ui-kpi-card[data-tone=success]{border-top-color:var(--p-color-success)}.p-ui-kpi-card[data-tone=warning]{border-top-color:var(--p-color-warning)}.p-ui-kpi-card[data-tone=danger]{border-top-color:var(--p-color-danger)}.p-ui-kpi-card[aria-pressed=true]{border-color:var(--p-color-teal);background:var(--p-color-teal-soft)}.p-ui-kpi-label{color:var(--p-color-muted);font-size:var(--p-font-size-small);font-weight:var(--p-font-weight-semibold)}.p-ui-kpi-value{color:var(--p-color-ink-strong);font-size:28px;line-height:1}.p-ui-status-pill{border-radius:var(--p-radius-pill);min-height:26px;color:var(--p-color-muted);background:var(--p-color-soft);font-size:var(--p-font-size-caption);font-weight:var(--p-font-weight-bold);white-space:nowrap;align-items:center;padding:3px 10px;display:inline-flex}.p-ui-status-pill[data-tone=info]{color:var(--p-color-blue);background:var(--p-color-blue-soft)}.p-ui-status-pill[data-tone=success]{color:var(--p-color-success);background:var(--p-color-success-soft)}.p-ui-status-pill[data-tone=warning]{color:var(--p-color-warning);background:var(--p-color-warning-soft)}.p-ui-status-pill[data-tone=danger]{color:var(--p-color-danger);background:var(--p-color-danger-soft)}.p-ui-tabs{align-items:stretch;gap:var(--p-space-1);border-bottom:1px solid var(--p-color-line);display:flex;overflow-x:auto}.p-ui-tabs-tab{align-items:center;gap:var(--p-space-2);min-height:48px;padding:0 var(--p-space-4);color:var(--p-color-muted);font:inherit;font-weight:var(--p-font-weight-semibold);white-space:nowrap;cursor:pointer;background:0 0;border:0;border-bottom:3px solid #0000;display:inline-flex}.p-ui-tabs-tab[aria-selected=true]{border-bottom-color:var(--p-color-teal);color:var(--p-color-teal)}.p-ui-tabs-count{border-radius:var(--p-radius-pill);min-width:24px;min-height:24px;padding:0 var(--p-space-2);color:var(--p-color-muted);background:var(--p-color-soft);font-size:var(--p-font-size-caption);font-weight:var(--p-font-weight-bold);place-items:center;display:inline-grid}.p-ui-segmented{align-items:center;gap:var(--p-space-1);border:1px solid var(--p-color-line);border-radius:var(--p-radius-md);padding:var(--p-space-1);background:var(--p-color-soft);display:inline-flex}.p-ui-segmented-option{align-items:center;gap:var(--p-space-2);border-radius:var(--p-radius-sm);min-height:34px;padding:0 var(--p-space-3);color:var(--p-color-muted);font:inherit;font-size:var(--p-font-size-small);font-weight:var(--p-font-weight-semibold);cursor:pointer;background:0 0;border:1px solid #0000;display:inline-flex}.p-ui-segmented-option[aria-checked=true]{border-color:var(--p-color-line-strong);color:var(--p-color-teal);background:var(--p-color-surface);box-shadow:var(--p-shadow-sm)}.p-ui-segmented-count{border-radius:var(--p-radius-pill);min-width:22px;padding:1px var(--p-space-1);background:var(--p-color-teal-soft);font-size:var(--p-font-size-caption);font-weight:var(--p-font-weight-bold);place-items:center;display:inline-grid}.p-ui-field{gap:var(--p-space-2);flex-direction:column;min-width:0;display:flex}.p-ui-field-label{color:var(--p-color-ink);font-size:var(--p-font-size-small);font-weight:var(--p-font-weight-bold)}.p-ui-field-description{color:var(--p-color-muted);font-size:var(--p-font-size-caption)}.p-ui-input,.p-ui-select,.p-ui-textarea{box-sizing:border-box;border:1px solid var(--p-color-line-strong);border-radius:var(--p-radius-md);width:100%;color:var(--p-color-ink);background:var(--p-color-surface);font:inherit;padding:10px 12px}.p-ui-input,.p-ui-select{min-height:42px}.p-ui-select{appearance:none;background-image:linear-gradient(45deg, transparent 50%, var(--p-color-muted) 50%), linear-gradient(135deg, var(--p-color-muted) 50%, transparent 50%);background-position:right 21px center,right 16px center;background-repeat:no-repeat;background-size:5px 5px;padding-right:40px}@media (forced-colors:active){.p-ui-select{appearance:auto;background-image:none;padding-right:12px}}.p-ui-textarea{resize:vertical;min-height:112px}.p-ui-input[aria-invalid=true],.p-ui-select[aria-invalid=true],.p-ui-textarea[aria-invalid=true]{border-color:var(--p-color-danger)}.p-ui-field-error{color:var(--p-color-danger);font-size:var(--p-font-size-caption);font-weight:var(--p-font-weight-semibold)}.p-ui-field-footer{justify-content:space-between;gap:var(--p-space-3);display:flex}.p-ui-field-count{color:var(--p-color-subtle);font-size:var(--p-font-size-caption);margin-left:auto}.p-ui-search-field{position:relative}.p-ui-search-input{padding-left:var(--p-space-4)}.p-ui-table-scroll{width:100%;overflow:auto visible}.p-ui-table{border-collapse:collapse;width:100%;color:var(--p-color-ink);background:var(--p-color-surface)}.p-ui-table th{border-bottom:1px solid var(--p-color-line-strong);color:var(--p-color-muted);background:var(--p-color-soft);font-size:var(--p-font-size-caption);font-weight:var(--p-font-weight-bold);text-align:left;white-space:nowrap;padding:12px 14px}.p-ui-table td{border-bottom:1px solid var(--p-color-line);vertical-align:top;padding:14px}.p-ui-table th[data-align=center],.p-ui-table td[data-align=center]{text-align:center}.p-ui-table th[data-align=end],.p-ui-table td[data-align=end]{text-align:right}.p-ui-table-row[data-selectable=true]{cursor:pointer}.p-ui-table-row[data-selectable=true]:hover{background:var(--p-color-teal-soft)}.p-ui-table-row[data-selected=true]{background:var(--p-color-teal-soft);box-shadow:inset 3px 0 0 var(--p-color-teal)}.p-ui-table-empty-row td{padding:var(--p-space-8);color:var(--p-color-muted);text-align:center}.p-ui-pagination{justify-content:space-between;align-items:center;gap:var(--p-space-4);padding:var(--p-space-3) 0;display:flex}.p-ui-pagination-range{color:var(--p-color-muted);font-size:var(--p-font-size-small)}.p-ui-pagination-controls{align-items:center;gap:var(--p-space-1);display:flex}.p-ui-pagination-page{border-radius:var(--p-radius-sm);width:34px;min-height:34px;color:var(--p-color-muted);font:inherit;font-size:var(--p-font-size-caption);font-weight:var(--p-font-weight-bold);cursor:pointer;background:0 0;border:1px solid #0000}.p-ui-pagination-page[aria-current=page]{border-color:var(--p-color-teal);color:var(--p-color-teal);background:var(--p-color-teal-soft)}.p-ui-inline-alert{justify-content:space-between;align-items:flex-start;gap:var(--p-space-4);border:1px solid var(--p-color-blue);border-radius:var(--p-radius-md);padding:var(--p-space-3) var(--p-space-4);color:var(--p-color-blue);background:var(--p-color-blue-soft);display:flex}.p-ui-inline-alert[data-tone=warning]{border-color:var(--p-color-warning);color:var(--p-color-warning);background:var(--p-color-warning-soft)}.p-ui-inline-alert[data-tone=error]{border-color:var(--p-color-danger);color:var(--p-color-danger);background:var(--p-color-danger-soft)}.p-ui-inline-alert[data-tone=success]{border-color:var(--p-color-success);color:var(--p-color-success);background:var(--p-color-success-soft)}.p-ui-inline-alert-copy{min-width:0}.p-ui-inline-alert-title{margin-bottom:var(--p-space-1);display:block}.p-ui-inline-alert-body{color:var(--p-color-ink);font-size:var(--p-font-size-small)}.p-ui-empty-state,.p-ui-error-state,.p-ui-loading-state{justify-content:center;align-items:center;gap:var(--p-space-3);min-height:180px;padding:var(--p-space-8);color:var(--p-color-muted);text-align:center;flex-direction:column;display:flex}.p-ui-empty-state-icon{border-radius:var(--p-radius-pill);width:48px;height:48px;color:var(--p-color-teal);background:var(--p-color-teal-soft);place-items:center;display:grid}.p-ui-empty-state-title,.p-ui-error-state-title{color:var(--p-color-ink);font-size:var(--p-font-size-section-title);margin:0}.p-ui-empty-state-description,.p-ui-error-state-message{max-width:520px;margin:0}.p-ui-loading-state{min-height:120px}.p-ui-loading-spinner{border:3px solid var(--p-color-line);border-top-color:var(--p-color-teal);border-radius:var(--p-radius-pill);width:28px;height:28px;animation:.8s linear infinite p-ui-spin}.p-ui-confirm-dialog{padding:var(--p-space-5)}.p-ui-confirm-dialog-actions{justify-content:flex-end;align-items:center;gap:var(--p-space-2);display:flex}.p-ui-breadcrumb{color:var(--p-color-muted);font-size:var(--p-font-size-small)}.p-ui-breadcrumb-list{align-items:center;gap:var(--p-space-2);flex-wrap:wrap;margin:0;padding:0;list-style:none;display:flex}.p-ui-breadcrumb-item{align-items:center;gap:var(--p-space-2);display:inline-flex}.p-ui-breadcrumb-item [aria-current=page]{color:var(--p-color-ink);font-weight:var(--p-font-weight-semibold)}.p-ui-breadcrumb-link{color:var(--p-color-teal);font:inherit;text-underline-offset:2px;cursor:pointer;background:0 0;border:0;padding:0;text-decoration:underline}.p-ui-breadcrumb-separator{color:var(--p-color-subtle)}.p-ui-visually-hidden{clip:rect(0 0 0 0);clip-path:inset(50%);white-space:nowrap;width:1px;height:1px;position:absolute;overflow:hidden}.p-ui-button:focus-visible,.p-ui-kpi-card:focus-visible,.p-ui-tabs-tab:focus-visible,.p-ui-segmented-option:focus-visible,.p-ui-input:focus-visible,.p-ui-select:focus-visible,.p-ui-textarea:focus-visible,.p-ui-table-row:focus-visible,.p-ui-pagination-page:focus-visible,.p-ui-breadcrumb-link:focus-visible{box-shadow:var(--p-focus-ring);outline:none}@media (max-width:1279px){.p-ui-page-header{grid-template-columns:1fr}.p-ui-page-actions{flex-wrap:wrap;justify-content:flex-start}.p-ui-pagination{flex-direction:column;align-items:flex-start}.p-ui-segmented{max-width:100%;overflow-x:auto}}@keyframes p-ui-spin{to{transform:rotate(360deg)}}"],
	["app/shell.css", ".p-root{box-sizing:border-box;color:var(--p-color-ink)}.p-shell-status{text-align:center;color:var(--p-color-muted);margin:0;padding:48px 24px}"],
	["app/app-shell.css", ".p-app-navigation{align-self:stretch;align-items:stretch;gap:var(--p-space-1);flex:auto;min-width:0;display:flex}.p-app-nav-button{justify-content:center;align-items:center;gap:var(--p-space-2);min-width:0;padding:0 var(--p-space-3);color:var(--p-color-muted);font:inherit;font-size:var(--p-font-size-small);font-weight:var(--p-font-weight-semibold);white-space:nowrap;cursor:pointer;background:0 0;border:0;border-bottom:3px solid #0000;display:inline-flex}.p-app-nav-button[aria-current=page]{border-bottom-color:var(--p-color-teal);color:var(--p-color-teal)}.p-app-nav-button:hover{color:var(--p-color-teal);background:var(--p-color-teal-soft)}.p-app-nav-button:focus-visible{box-shadow:inset var(--p-focus-ring);outline:none}.p-app-nav-phase{border-radius:var(--p-radius-pill);padding:2px var(--p-space-2);color:var(--p-color-violet);background:var(--p-color-violet-soft);font-size:var(--p-font-size-caption);font-weight:var(--p-font-weight-bold)}.p-app-header{border-bottom:1px solid var(--p-color-line);background:var(--p-color-surface)}.p-app-header-inner{box-sizing:border-box;align-items:center;gap:var(--p-space-4);width:100%;max-width:1280px;min-height:64px;padding:0 var(--p-space-6);margin:0 auto;display:flex}.p-app-brand{color:var(--p-color-ink-strong);font-size:var(--p-font-size-section-title);font-weight:var(--p-font-weight-bold);letter-spacing:-.02em;flex:none}.p-app-demo-badge{border-radius:var(--p-radius-pill);padding:var(--p-space-1) var(--p-space-2);color:var(--p-color-warning);background:var(--p-color-warning-soft);font-size:var(--p-font-size-caption);font-weight:var(--p-font-weight-bold);letter-spacing:.06em;flex:none}.p-app-account{align-items:center;gap:var(--p-space-3);flex:0 auto;min-width:0;margin-left:auto;display:flex}.p-app-account-label{max-width:180px;color:var(--p-color-ink);font-size:var(--p-font-size-small);font-weight:var(--p-font-weight-semibold);text-overflow:ellipsis;white-space:nowrap;overflow:hidden}.p-app-next-phase{min-height:420px;padding:var(--p-space-8) var(--p-space-6);place-items:center;display:grid}.p-app-next-phase-card{box-sizing:border-box;border:1px solid var(--p-color-line);border-radius:var(--p-radius-xl);width:100%;max-width:560px;padding:var(--p-space-8);background:var(--p-color-surface);box-shadow:var(--p-shadow-md);text-align:center}.p-app-next-phase-title{color:var(--p-color-ink-strong);font-size:var(--p-font-size-page-title);margin:0;line-height:1.12}.p-app-next-phase-kicker{margin-top:var(--p-space-3);color:var(--p-color-violet);font-size:var(--p-font-size-small);letter-spacing:.04em;display:block}.p-app-next-phase-description{margin:var(--p-space-4) 0 var(--p-space-6);color:var(--p-color-muted)}.p-app-shell{min-height:100%;color:var(--p-color-ink);background:var(--p-color-canvas);overflow-x:hidden}.p-app-main{box-sizing:border-box;width:100%;max-width:1280px;padding:var(--p-space-6);margin:0 auto}.p-app-notice{margin-bottom:var(--p-space-4)}.p-app-content{min-width:0}.p-app-minimum{min-height:480px;padding:var(--p-space-8);place-items:center;display:grid}.p-app-minimum-card{border:1px solid var(--p-color-line);border-radius:var(--p-radius-xl);max-width:520px;padding:var(--p-space-8);background:var(--p-color-surface);box-shadow:var(--p-shadow-md);text-align:center}.p-app-minimum-title{color:var(--p-color-ink-strong);font-size:var(--p-font-size-page-title);margin:0;line-height:1.12}.p-app-minimum-description{margin:var(--p-space-3) 0 0;color:var(--p-color-muted)}.p-app-shell[data-composition=persisted] .p-app-header-inner{flex-wrap:wrap}.p-app-shell[data-composition=persisted] .p-app-minimum{min-height:0;padding:var(--p-space-6)}.p-app-measuring{margin:var(--p-space-6);color:var(--p-color-muted)}"],
	["views/auth/auth.css", ".p-auth-state{z-index:2;min-height:420px;padding:var(--p-space-8);background:var(--p-color-canvas);place-items:center;display:grid;position:relative}.p-auth-state-card{border:1px solid var(--p-color-line);border-radius:var(--p-radius-xl);width:min(100%,560px);padding:var(--p-space-8);background:var(--p-color-surface);box-shadow:var(--p-shadow-md)}.p-auth-state-eyebrow{margin:0 0 var(--p-space-2);color:var(--p-color-teal);font-size:var(--p-font-size-caption);font-weight:var(--p-font-weight-bold);letter-spacing:.08em;text-transform:uppercase}.p-auth-state-title{color:var(--p-color-ink-strong);font-size:var(--p-font-size-page-title);line-height:var(--p-line-height-compact);margin:0}.p-auth-state-description,.p-auth-state-reference{margin:var(--p-space-4) 0 0;color:var(--p-color-muted)}.p-auth-state-reference{font-size:var(--p-font-size-small)}.p-auth-state-actions{gap:var(--p-space-3);margin-top:var(--p-space-6);flex-wrap:wrap;display:flex}.p-auth-account-controls{justify-content:flex-end;padding:8px 24px;display:flex}.p-auth-absolute-warning{border-top:1px solid var(--p-color-line);background:var(--p-color-surface);justify-content:space-between;align-items:center;gap:16px;padding:12px 24px;display:flex}.p-auth-platform-label{color:var(--p-color-muted);font-size:12px}"],
	["views/auth/demo-login.css", ".p-login-page{box-sizing:border-box;min-height:100%;padding:var(--p-space-10) var(--p-space-6);color:var(--p-color-ink);background:var(--p-color-canvas);place-items:center;display:grid}.p-login-panel{box-sizing:border-box;width:min(100%,960px);padding:var(--p-space-10);border:1px solid var(--p-color-line);border-radius:var(--p-radius-xl);background:var(--p-color-surface);box-shadow:var(--p-shadow-lg)}.p-login-header{max-width:760px;margin:0 auto var(--p-space-8);text-align:center}.p-login-eyebrow{margin:0 0 var(--p-space-3);color:var(--p-color-teal);font-size:var(--p-font-size-caption);font-weight:var(--p-font-weight-bold);letter-spacing:.12em;text-transform:uppercase}.p-login-title{color:var(--p-color-ink-strong);font-size:var(--p-font-size-page-title);letter-spacing:-.025em;margin:0;line-height:1.12}.p-login-description{margin:var(--p-space-4) 0 0;color:var(--p-color-muted);line-height:1.6}.p-login-notice{margin-bottom:var(--p-space-5)}.p-login-state{padding:var(--p-space-8) 0}.p-login-account-list{gap:var(--p-space-4);grid-template-columns:repeat(auto-fit,minmax(min(100%,260px),1fr));margin:0;padding:0;list-style:none;display:grid}.p-login-account-item{min-width:0}.p-login-account-card{box-sizing:border-box;justify-content:space-between;align-items:center;gap:var(--p-space-4);width:100%;min-height:128px;padding:var(--p-space-5);border:1px solid var(--p-color-line);border-radius:var(--p-radius-lg);color:var(--p-color-ink);background:var(--p-color-surface);box-shadow:var(--p-shadow-sm);font:inherit;text-align:left;cursor:pointer;transition:border-color .16s,box-shadow .16s,transform .16s;display:flex}.p-login-account-card:hover:not(:disabled){border-color:var(--p-color-teal);box-shadow:var(--p-shadow-md);transform:translateY(-1px)}.p-login-account-card:focus-visible{border-color:var(--p-color-teal);box-shadow:var(--p-focus-ring), var(--p-shadow-md);outline:none}.p-login-account-card:disabled{color:var(--p-color-subtle);background:var(--p-color-soft);cursor:not-allowed}.p-login-account-card[aria-busy=true]{border-color:var(--p-color-teal);background:var(--p-color-teal-soft)}.p-login-account-copy{gap:var(--p-space-2);min-width:0;display:grid}.p-login-account-label{color:var(--p-color-ink-strong);font-size:var(--p-font-size-section-title);font-weight:var(--p-font-weight-bold);line-height:var(--p-line-height-compact)}.p-login-account-description{color:var(--p-color-muted);font-size:var(--p-font-size-small);line-height:1.5}.p-login-account-action{color:var(--p-color-teal);font-size:var(--p-font-size-small);font-weight:var(--p-font-weight-bold);white-space:nowrap;flex:none}@media (prefers-reduced-motion:reduce){.p-login-account-card{transition:none}}"],
	["views/dashboard/dashboard.css", ".p-dash-page{gap:var(--p-space-4);min-width:0;color:var(--p-color-ink);display:grid}.p-dash-header-meta{align-items:center;gap:var(--p-space-2) var(--p-space-5);color:var(--p-color-subtle);font-size:var(--p-font-size-caption);font-variant-numeric:tabular-nums;flex-wrap:wrap;display:flex}.p-dash-metrics{gap:var(--p-space-3);grid-template-columns:repeat(4,minmax(0,1fr));display:grid}.p-dash-work-grid{gap:var(--p-space-4);grid-template-columns:minmax(0,1.05fr) minmax(0,.95fr);min-width:0;display:grid}.p-dash-panel{border:1px solid var(--p-color-line);border-radius:var(--p-radius-lg);background:var(--p-color-surface);min-width:0;box-shadow:var(--p-shadow-sm)}.p-dash-panel-header{justify-content:space-between;align-items:center;gap:var(--p-space-3);min-height:58px;padding:var(--p-space-2) var(--p-space-4);border-bottom:1px solid var(--p-color-line);display:flex}.p-dash-panel-heading{padding:var(--p-space-1);color:var(--p-color-ink);font:inherit;text-align:left;cursor:pointer;background:0 0;border:0;flex:1;gap:2px;display:grid}.p-dash-panel-heading span{font-size:var(--p-font-size-section-title);letter-spacing:-.015em;font-weight:700}.p-dash-panel-heading small{color:var(--p-color-subtle);font-size:var(--p-font-size-caption);font-weight:500}.p-dash-panel-heading:hover span{color:var(--p-color-teal)}.p-dash-panel-heading:focus-visible{border-radius:var(--p-radius-sm);box-shadow:var(--p-focus-ring);outline:none}.p-dash-panel-count{border-radius:var(--p-radius-pill);min-width:28px;min-height:28px;padding:0 var(--p-space-2);color:var(--p-color-muted);background:var(--p-color-soft);font-size:var(--p-font-size-caption);font-variant-numeric:tabular-nums;place-items:center;font-weight:700;display:inline-grid}.p-dash-work-list{padding:0 var(--p-space-4);margin:0;list-style:none}.p-dash-work-row{align-items:center;gap:var(--p-space-4);min-height:86px;padding:var(--p-space-3) 0;border-bottom:1px solid var(--p-color-line);grid-template-columns:minmax(0,1fr) auto;display:grid}.p-dash-work-row:last-child{border-bottom:0}.p-dash-work-copy{gap:var(--p-space-2);min-width:0;display:grid}.p-dash-job-line{min-width:0;color:var(--p-color-ink);font-size:var(--p-font-size-small);align-items:baseline;font-weight:700;display:flex;overflow:hidden}.p-dash-job-line>span:first-child{white-space:nowrap;flex:none}.p-dash-job-line>[aria-hidden=true]{white-space:pre}.p-dash-file-name{min-width:0;color:var(--p-color-muted);text-overflow:ellipsis;white-space:nowrap;overflow:hidden}.p-dash-work-meta{gap:var(--p-space-1) var(--p-space-3);color:var(--p-color-subtle);font-size:var(--p-font-size-caption);flex-wrap:wrap;line-height:1.45;display:flex}.p-dash-work-actions{justify-content:flex-end;align-items:center;gap:var(--p-space-2);flex-wrap:wrap;display:flex}.p-dash-progress-row{align-items:center;gap:var(--p-space-2);max-width:250px;color:var(--p-color-blue);font-size:var(--p-font-size-caption);font-variant-numeric:tabular-nums;grid-template-columns:minmax(96px,1fr) auto;display:grid}.p-dash-progress{border-radius:var(--p-radius-pill);appearance:none;background:var(--p-color-soft);border:0;width:100%;height:7px;overflow:hidden}.p-dash-progress::-webkit-progress-bar{border-radius:var(--p-radius-pill);background:var(--p-color-soft)}.p-dash-progress::-webkit-progress-value{border-radius:var(--p-radius-pill);background:var(--p-color-blue);transition:width .22s}.p-dash-progress::-moz-progress-bar{border-radius:var(--p-radius-pill);background:var(--p-color-blue);transition:width .22s}.p-dash-recent{border:1px solid var(--p-color-line);border-radius:var(--p-radius-lg);background:var(--p-color-surface);min-width:0;box-shadow:var(--p-shadow-sm);overflow:hidden}.p-dash-recent-header{align-items:end;gap:var(--p-space-5);padding:var(--p-space-4);border-bottom:1px solid var(--p-color-line);grid-template-columns:auto minmax(0,1fr);display:grid}.p-dash-recent-header h2{color:var(--p-color-ink);font-size:var(--p-font-size-section-title);letter-spacing:-.015em;margin:0 0 7px}.p-dash-recent>.p-ui-pagination{padding-inline:var(--p-space-4)}.p-dash-filters{align-items:end;gap:var(--p-space-2);grid-template-columns:minmax(180px,1.3fr) minmax(136px,.8fr) minmax(136px,.8fr) auto;min-width:0;display:grid}.p-dash-filter-action{justify-content:flex-end;align-items:center;min-height:40px;display:flex}.p-dash-table-job{gap:2px;min-width:0;display:grid}.p-dash-table-job strong{color:var(--p-color-ink);font-size:var(--p-font-size-small)}.p-dash-table-file{color:var(--p-color-subtle);font-size:var(--p-font-size-caption);text-overflow:ellipsis;white-space:nowrap;overflow:hidden}.p-dash-footer{justify-content:space-between;gap:var(--p-space-2) var(--p-space-4);padding:0 var(--p-space-1) var(--p-space-2);color:var(--p-color-subtle);font-size:var(--p-font-size-caption);flex-wrap:wrap;display:flex}.p-dash-loading{gap:var(--p-space-4);grid-template-columns:repeat(2,minmax(0,1fr));display:grid}.p-dash-skeleton{border:1px solid var(--p-color-line);border-radius:var(--p-radius-lg);background:var(--p-color-soft);min-height:150px;box-shadow:var(--p-shadow-sm);animation:1.2s ease-in-out infinite alternate p-dash-skeleton-pulse}.p-dash-skeleton-metrics,.p-dash-skeleton-table{grid-column:1/-1}.p-dash-skeleton-metrics{min-height:110px}.p-dash-skeleton-table{min-height:360px}.p-dash-visually-hidden{clip:rect(0 0 0 0);clip-path:inset(50%);white-space:nowrap;width:1px;height:1px;position:absolute;overflow:hidden}@keyframes p-dash-skeleton-pulse{0%{opacity:.62}to{opacity:1}}@media (max-width:1180px){.p-dash-work-grid,.p-dash-recent-header{grid-template-columns:minmax(0,1fr)}}@media (max-width:900px){.p-dash-metrics,.p-dash-filters{grid-template-columns:repeat(2,minmax(0,1fr))}.p-dash-filter-action{justify-content:flex-start}}@media (prefers-reduced-motion:reduce){.p-dash-progress::-webkit-progress-value{transition:none}.p-dash-progress::-moz-progress-bar{transition:none}.p-dash-skeleton{animation:none}}"],
	["views/upload/upload.css", ".p-upload-page{gap:var(--p-space-4);min-width:0;color:var(--p-color-ink);display:grid}.p-upload-form{align-items:start;gap:var(--p-space-4);grid-template-columns:minmax(0,1.6fr) minmax(280px,.8fr);min-width:0;display:grid}.p-upload-file-field{gap:var(--p-space-2);display:grid}.p-upload-drop-zone{justify-content:center;align-items:center;gap:var(--p-space-2);border:2px dashed var(--p-color-line-strong);border-radius:var(--p-radius-lg);min-height:210px;padding:var(--p-space-6);color:var(--p-color-muted);background:var(--p-color-soft);text-align:center;cursor:pointer;flex-direction:column;display:flex}.p-upload-drop-zone:hover:not([aria-disabled=true]){border-color:var(--p-color-teal);background:var(--p-color-teal-soft)}.p-upload-drop-zone[aria-invalid=true]{border-color:var(--p-color-danger);background:var(--p-color-danger-soft)}.p-upload-drop-zone[aria-disabled=true]{cursor:not-allowed;opacity:.72}.p-upload-drop-zone:focus-visible,.p-upload-selected-file:focus-visible{box-shadow:var(--p-focus-ring);outline:none}.p-upload-drop-zone strong{color:var(--p-color-ink);font-size:var(--p-font-size-section-title)}.p-upload-drop-icon{border-radius:var(--p-radius-pill);width:48px;height:48px;color:var(--p-color-teal);background:var(--p-color-teal-soft);font-size:24px;font-weight:var(--p-font-weight-bold);place-items:center;display:grid}.p-upload-selected-file{justify-content:space-between;align-items:center;gap:var(--p-space-4);border:1px solid var(--p-color-line);border-radius:var(--p-radius-lg);min-height:82px;padding:var(--p-space-4);background:var(--p-color-soft);display:flex}.p-upload-file-copy{gap:var(--p-space-1);min-width:0;display:grid}.p-upload-file-copy strong{overflow-wrap:anywhere}.p-upload-file-copy span,.p-upload-limits{color:var(--p-color-muted);font-size:var(--p-font-size-caption)}.p-upload-file-actions,.p-upload-state-actions{align-items:center;gap:var(--p-space-2);flex-wrap:wrap;display:flex}.p-upload-limits{gap:var(--p-space-2) var(--p-space-4);flex-wrap:wrap;display:flex}.p-upload-field-error{color:var(--p-color-danger);font-size:var(--p-font-size-caption);font-weight:var(--p-font-weight-semibold);margin:0}.p-upload-options-band{align-items:start;gap:var(--p-space-4);margin-top:var(--p-space-5);padding-top:var(--p-space-5);border-top:1px solid var(--p-color-line);grid-template-columns:minmax(180px,.7fr) minmax(0,1.3fr);display:grid}.p-upload-summary-column{gap:var(--p-space-3);display:grid}.p-upload-submit button{width:100%}.p-upload-summary-list{gap:0;margin:0;display:grid}.p-upload-summary-row{gap:var(--p-space-3);padding:var(--p-space-3) 0;border-bottom:1px solid var(--p-color-line);grid-template-columns:minmax(100px,.8fr) minmax(0,1.2fr);display:grid}.p-upload-summary-row:first-child{padding-top:0}.p-upload-summary-row:last-child{border-bottom:0;padding-bottom:0}.p-upload-summary-row dt{color:var(--p-color-muted);font-size:var(--p-font-size-small);font-weight:var(--p-font-weight-semibold)}.p-upload-summary-row dd{overflow-wrap:anywhere;min-width:0;color:var(--p-color-ink);font-size:var(--p-font-size-small);text-align:right;margin:0}.p-upload-state-panel{gap:var(--p-space-2);border:1px solid var(--p-color-blue);border-radius:var(--p-radius-md);padding:var(--p-space-4);color:var(--p-color-blue);background:var(--p-color-blue-soft);display:grid}.p-upload-progress{border-radius:var(--p-radius-pill);background:var(--p-color-surface);width:100%;height:9px;overflow:hidden}.p-upload-progress span{border-radius:inherit;background:var(--p-color-blue);height:100%;transition:width .18s;display:block}.p-upload-state-detail{margin-top:var(--p-space-1);display:block}.p-upload-terminal-state{gap:var(--p-space-3);display:grid}.p-upload-terminal-action{justify-self:start}.p-upload-duplicate-card{gap:var(--p-space-4);display:grid}.p-upload-duplicate-card p{margin:0}.p-upload-visually-hidden{clip:rect(0 0 0 0);clip-path:inset(50%);white-space:nowrap;width:1px;height:1px;position:absolute;overflow:hidden}@media (max-width:1100px){.p-upload-form{grid-template-columns:minmax(0,1fr)}}@media (max-width:760px){.p-upload-options-band,.p-upload-summary-column{grid-template-columns:minmax(0,1fr)}.p-upload-selected-file{flex-direction:column;align-items:flex-start}}@media (prefers-reduced-motion:reduce){.p-upload-progress span{transition:none}}"],
	["views/job-details/job-details.css", ".p-job-page{min-width:0}.p-job-header{gap:var(--p-space-3);display:grid}.p-job-header-surface{border:1px solid var(--p-color-line);border-radius:var(--p-radius-lg);padding:var(--p-space-5);background:var(--p-color-surface);box-shadow:var(--p-shadow-sm)}.p-job-header-meta{gap:var(--p-space-4);grid-template-columns:repeat(5,minmax(0,1fr));display:grid}.p-job-header-meta-item{align-content:start;gap:var(--p-space-1);min-width:0;display:grid}.p-job-header-meta-item>span{color:var(--p-color-subtle);font-size:var(--p-font-size-caption);font-weight:var(--p-font-weight-semibold)}.p-job-header-meta-item>strong{color:var(--p-color-ink);font-size:var(--p-font-size-small);overflow-wrap:anywhere}.p-job-header-reason{border-top:1px solid var(--p-color-line);padding-top:var(--p-space-3);grid-column:1/-1}.p-job-connection{color:var(--p-color-success)}.p-job-connection[data-interrupted=true]{color:var(--p-color-danger)}.p-job-tabs{margin-top:var(--p-space-4);border:1px solid var(--p-color-line);border-radius:var(--p-radius-lg);padding:0 var(--p-space-3);background:var(--p-color-surface)}.p-job-panel{min-width:0;margin-top:var(--p-space-4)}.p-job-panel-placeholder{border:1px dashed var(--p-color-line-strong);border-radius:var(--p-radius-lg);padding:var(--p-space-8);color:var(--p-color-muted);background:var(--p-color-surface);text-align:center;margin:0}.p-job-overview{gap:var(--p-space-4);display:grid}.p-job-kpis{gap:var(--p-space-3);grid-template-columns:repeat(4,minmax(0,1fr));display:grid}.p-job-overview-grid{gap:var(--p-space-4);grid-template-columns:minmax(0,1.45fr) minmax(280px,.75fr);align-items:start;display:grid}.p-job-lifecycle{grid-template-columns:repeat(6,minmax(0,1fr));margin:0;padding:0;list-style:none;display:grid}.p-job-lifecycle-step{gap:var(--p-space-1);min-width:0;padding:var(--p-space-8) var(--p-space-2) 0 0;color:var(--p-color-muted);display:grid;position:relative}.p-job-lifecycle-step:before{content:\"\";top:var(--p-space-2);background:var(--p-color-line);height:3px;position:absolute;left:0;right:0}.p-job-lifecycle-step:after{content:\"\";top:var(--p-space-1);border:3px solid var(--p-color-line-strong);border-radius:var(--p-radius-pill);background:var(--p-color-surface);width:12px;height:12px;position:absolute;left:0}.p-job-lifecycle-step[data-state=done]:before,.p-job-lifecycle-step[data-state=current]:before{background:var(--p-color-teal)}.p-job-lifecycle-step[data-state=done]:after{border-color:var(--p-color-teal);background:var(--p-color-teal)}.p-job-lifecycle-step[data-state=current]:after{border-color:var(--p-color-warning);background:var(--p-color-warning-soft)}.p-job-lifecycle-step[data-state=failed]:after{border-color:var(--p-color-danger);background:var(--p-color-danger-soft)}.p-job-lifecycle-step>span{color:var(--p-color-ink);font-size:var(--p-font-size-small);font-weight:var(--p-font-weight-bold);overflow-wrap:anywhere}.p-job-lifecycle-step>small{font-size:var(--p-font-size-caption)}.p-job-breakdown{gap:0 var(--p-space-4);grid-template-columns:repeat(2,minmax(0,1fr));margin:0;display:grid}.p-job-breakdown-row{justify-content:space-between;align-items:center;gap:var(--p-space-3);border-bottom:1px solid var(--p-color-line);min-width:0;padding:var(--p-space-3) 0;display:flex}.p-job-breakdown-row>dt{color:var(--p-color-muted)}.p-job-breakdown-value{color:var(--p-color-ink);font-weight:var(--p-font-weight-bold);margin:0}.p-job-lineage{gap:var(--p-space-3);grid-template-columns:repeat(2,minmax(0,1fr));display:grid}.p-job-lineage-item{align-content:start;gap:var(--p-space-2);border:1px solid var(--p-color-line);border-radius:var(--p-radius-md);min-width:0;padding:var(--p-space-3);background:var(--p-color-soft);display:grid}.p-job-lineage-item[data-current=true]{border-color:var(--p-color-teal);background:var(--p-color-teal-soft)}.p-job-lineage-item>span,.p-job-lineage-empty{color:var(--p-color-muted);font-size:var(--p-font-size-caption);font-weight:var(--p-font-weight-semibold);margin:0}.p-job-lineage-item>strong{color:var(--p-color-ink);overflow-wrap:anywhere}.p-job-failure{justify-items:start;gap:var(--p-space-4);display:grid}.p-job-failure-reasons{padding-left:var(--p-space-5);margin:0}.p-job-failure-time{color:var(--p-color-muted);font-size:var(--p-font-size-small);margin:0}.p-job-record-filters{gap:var(--p-space-3);margin-bottom:var(--p-space-4);grid-template-columns:repeat(2,minmax(180px,260px));display:grid}.p-job-record-state{justify-items:start;gap:var(--p-space-1);display:grid}.p-job-record-state>small{color:var(--p-color-muted);font-size:var(--p-font-size-caption);overflow-wrap:anywhere}.p-job-record-missing{color:var(--p-color-subtle)}.p-job-record-placeholder{justify-items:start;gap:var(--p-space-3);border:1px solid var(--p-color-line);border-radius:var(--p-radius-lg);padding:var(--p-space-5);background:var(--p-color-surface);box-shadow:var(--p-shadow-sm);display:grid}.p-job-record-placeholder>h2,.p-job-record-placeholder>p{margin:0}.p-job-record-placeholder>h2{color:var(--p-color-ink);font-size:var(--p-font-size-section-title)}.p-job-record-placeholder>p{color:var(--p-color-muted)}.p-job-attention{gap:var(--p-space-4);display:grid}.p-job-attention-results{min-width:0}.p-job-record-detail{gap:var(--p-space-4);display:grid}.p-job-record-detail>h2,.p-job-detail-section>h3,.p-job-detail-field h4,.p-job-detail-section>p{margin:0}.p-job-detail-toolbar,.p-job-detail-actions,.p-job-detail-field-heading,.p-job-detail-add-control{justify-content:space-between;align-items:end;gap:var(--p-space-3);display:flex}.p-job-detail-toolbar-actions{align-items:center;gap:var(--p-space-2);display:flex}.p-job-deleted{gap:var(--p-space-4);display:grid}.p-job-submit-dialog{gap:var(--p-space-4);padding:var(--p-space-5);display:grid}.p-job-submit-list{gap:var(--p-space-3);margin:0;padding:0;list-style:none;display:grid}.p-job-submit-list>li{gap:var(--p-space-2) var(--p-space-3);border:1px solid var(--p-color-line);border-radius:var(--p-radius-md);padding:var(--p-space-4);background:var(--p-color-soft);grid-template-columns:minmax(0,1fr) auto;display:grid}.p-job-submit-list label{align-items:center;gap:var(--p-space-2);display:flex}.p-job-submit-list p,.p-job-submit-fields{grid-column:1/-1;margin:0}.p-job-submit-fields{padding-left:var(--p-space-5)}.p-job-submit-held{color:var(--p-color-danger)}.p-job-submit-acknowledgement{align-items:start;gap:var(--p-space-2);border:1px solid var(--p-color-warning);border-radius:var(--p-radius-md);padding:var(--p-space-3);background:var(--p-color-warning-soft);display:flex}.p-job-submit-actions{justify-content:flex-end;gap:var(--p-space-2);display:flex}.p-job-detail-summary{gap:var(--p-space-3);grid-template-columns:repeat(3,minmax(0,1fr));display:grid}.p-job-detail-summary>div,.p-job-detail-section,.p-job-detail-field{border:1px solid var(--p-color-line);border-radius:var(--p-radius-lg);background:var(--p-color-surface)}.p-job-detail-summary>div{align-content:start;gap:var(--p-space-1);padding:var(--p-space-3);display:grid}.p-job-detail-summary span,.p-job-detail-comparison>div>span{color:var(--p-color-muted);font-size:var(--p-font-size-caption);font-weight:var(--p-font-weight-semibold)}.p-job-detail-summary strong,.p-job-detail-comparison strong{color:var(--p-color-ink);overflow-wrap:anywhere}.p-job-detail-section{gap:var(--p-space-4);padding:var(--p-space-4);display:grid}.p-job-detail-fields{gap:var(--p-space-3);display:grid}.p-job-detail-fields:empty{display:none}.p-job-detail-none{color:var(--p-color-muted)}.p-job-detail-field{gap:var(--p-space-3);padding:var(--p-space-4);background:var(--p-color-soft);display:grid}.p-job-detail-comparison{gap:var(--p-space-4);grid-template-columns:repeat(2,minmax(0,1fr));align-items:end;display:grid}.p-job-detail-comparison>div{gap:var(--p-space-2);display:grid}.p-job-detail-issues{padding-left:var(--p-space-5);color:var(--p-color-danger);margin:0}.p-job-detail-add-control>.p-ui-field{flex:1}.p-job-detail-values{gap:var(--p-space-3);grid-template-columns:repeat(2,minmax(0,1fr));margin:0;display:grid}.p-job-detail-values>div{border-bottom:1px solid var(--p-color-line);min-width:0;padding-bottom:var(--p-space-2)}.p-job-detail-values dt{color:var(--p-color-muted);font-size:var(--p-font-size-caption)}.p-job-detail-values dd{margin:var(--p-space-1) 0 0;overflow-wrap:anywhere}.p-job-profile-groups{gap:var(--p-space-4);display:grid}.p-job-profile-group{gap:var(--p-space-3);display:grid}.p-job-profile-group>h4{color:var(--p-color-ink);margin:0}@media (max-width:1279px){.p-job-header-meta{grid-template-columns:repeat(2,minmax(0,1fr))}.p-job-overview-grid{grid-template-columns:1fr}.p-job-record-filters{grid-template-columns:repeat(2,minmax(0,1fr))}.p-job-detail-summary,.p-job-detail-comparison{grid-template-columns:1fr}}"],
	["views/audit-history/audit-history.css", ".p-audit-page{gap:var(--p-space-5);display:grid}.p-audit-filters{gap:var(--p-space-4);grid-template-columns:minmax(12rem,1fr) minmax(12rem,1fr) auto;align-items:end;display:grid}.p-audit-filter-actions,.p-audit-filter-chips,.p-audit-state-change{gap:var(--p-space-2);align-items:center;display:flex}.p-audit-filter-chips{flex-wrap:wrap}.p-audit-filter-chip{gap:var(--p-space-2);padding:var(--p-space-1) var(--p-space-3);border:1px solid var(--p-color-line);border-radius:var(--p-radius-pill);background:var(--p-color-soft);align-items:center;display:inline-flex}.p-audit-filter-chip button{color:var(--p-color-muted);cursor:pointer;background:0 0;border:0}.p-audit-workspace{gap:var(--p-space-5);grid-template-columns:minmax(0,1fr) 360px;align-items:start;display:grid}.p-audit-list{gap:var(--p-space-4);min-width:0;display:grid}.p-audit-detail{min-width:0}.p-audit-detail-list{gap:var(--p-space-3) var(--p-space-4);grid-template-columns:minmax(7rem,auto) minmax(0,1fr);margin:0;display:grid}.p-audit-detail-list dt{color:var(--p-color-muted);font-weight:600}.p-audit-detail-list dd{overflow-wrap:anywhere;min-width:0;margin:0}.p-audit-detail-list dd>.p-ui-button{text-align:start;justify-content:flex-start;margin-inline-start:calc(var(--p-space-3) * -1)}.p-audit-event-cell{gap:var(--p-space-1);display:grid}.p-audit-event-cell small{color:var(--p-color-muted)}@media (max-width:1279px){.p-audit-workspace{grid-template-columns:minmax(0,1fr)}}@media (max-width:720px){.p-audit-filters{grid-template-columns:minmax(0,1fr)}}"]
]).map(([, e]) => e).join("\n"), Ss = /* @__PURE__ */ new WeakMap(), Cs = /* @__PURE__ */ new WeakSet();
function ws(e) {
	return Ss.has(e);
}
function Ts(e) {
	let t = Ss.get(e);
	return Ss.delete(e), Cs.add(e), t;
}
//#endregion
//#region src/element/uam-customer-portal.ts
var Es = ["embedded", "standalone"], Ds = 1e4, Os = 6e4;
function ks(e) {
	return Es.find((t) => t === e) ?? "embedded";
}
var As = class extends HTMLElement {
	#e;
	#t;
	#n;
	#r;
	#i;
	#a = !1;
	#o = hs();
	#s;
	#c;
	#l;
	#u;
	#d;
	#f = null;
	#p = Ur(jr);
	#m = !1;
	#h = "idle";
	#g;
	#_ = null;
	#v;
	#y = null;
	#b = null;
	#x = null;
	#S = 0;
	#C = 0;
	#w;
	#T = !1;
	#E;
	#D = (e) => {
		this.navigate(e);
	};
	#O = (e) => {
		this.#X({
			type: "navigate",
			target: { page: e }
		});
	};
	#k = () => {
		this.#X({ type: "confirm-leave" });
	};
	#A = () => {
		this.#X({ type: "cancel-leave" });
	};
	#j = () => {
		this.#X({ type: "dismiss-busy-notice" });
	};
	#M = (e) => {
		this.#X({
			type: "set-dirty",
			dirty: e
		});
	};
	#N = (e) => {
		this.#X({
			type: "set-busy",
			busy: e
		});
	};
	#P = (e) => {
		Nr(this, "uam:bulk-submitted", {
			jobId: e.jobId,
			rowCount: e.counts.total
		});
	};
	#F = (e) => {
		let { total: t, succeeded: n, failed: r } = e.counts;
		typeof t == "number" && typeof n == "number" && typeof r == "number" && Nr(this, "uam:bulk-completed", {
			jobId: e.jobId,
			total: t,
			succeeded: n,
			failed: r
		});
	};
	#I = () => {
		let e = this.#c;
		if (e !== void 0) {
			if (this.#l === "standalone" && this.#y === null) {
				this.#g = void 0, this.#$("idle"), this.#J();
				return;
			}
			this.#T = !1, this.#E = void 0, e.retry() && (this.#b = this.#y, this.#x = null, this.#g = void 0, this.#$(e.hasSession ? "ready" : "awaiting-token"));
		}
	};
	#L = (e) => {
		let t = this.#c;
		this.#l !== "standalone" || t === void 0 || t.hasSession || this.#b !== null || this.#_?.some((t) => t.id === e) !== !0 || (this.#Y(), this.#y = e, this.#b = e, this.#x = null, this.#T = !1, this.#E = void 0, this.#g = void 0, this.#$("awaiting-token"), t.requestInitial() || (this.#b = null, this.#$("idle")));
	};
	#R = () => {
		this.#Q(), this.#c?.sessionExpired(), this.#s?.clearSession(), this.#S += 1, this.#q(), this.#g = void 0, this.#$("idle");
	};
	constructor() {
		super(), this.#e = this.attachShadow({ mode: "open" });
		let e = document.createElement("style");
		e.textContent = xs, this.#t = document.createElement("div"), this.#e.append(e, this.#t);
	}
	get hostToken() {}
	set hostToken(e) {
		if (this.#i !== void 0 || ws(this)) {
			this.authMode === "embedded" && typeof e == "string" && this.#o.offer(e) && this.#B();
			return;
		}
		if (typeof e == "string" && e !== "" && e !== this.#d && (this.authMode !== "standalone" || this.#y !== null)) {
			if (this.#d = e, this.#s === void 0) {
				this.#u = e;
				return;
			}
			this.#V(this.#s, e);
		}
	}
	get initialTarget() {
		return this.#f;
	}
	set initialTarget(e) {
		this.#f = Vr(e), this.#m || this.#X({
			type: "reset",
			target: this.#f ?? jr
		}, !1);
	}
	get demoAccounts() {
		return this.#_;
	}
	set demoAccounts(e) {
		if (!(this.#i !== void 0 || ws(this))) {
			if (this.#_ = vs(e), this.#Y(), this.#s !== void 0 && this.#l === "standalone" && this.#c?.hasSession !== !0 && this.#y === null) {
				this.#g = void 0, this.#$("idle");
				return;
			}
			this.#ee();
		}
	}
	get authMode() {
		return this.#l ?? ks(this.getAttribute("auth-mode"));
	}
	static get observedAttributes() {
		return ["locale"];
	}
	attributeChangedCallback() {
		if (this.#r !== void 0) {
			this.#r.setLocale(this.getAttribute("locale") ?? "en-SG");
			return;
		}
		this.#ee();
	}
	navigate(e) {
		let t = Vr(e);
		if (this.#r !== void 0) {
			t !== null && this.#r.navigate(t);
			return;
		}
		t !== null && this.#X({
			type: "navigate",
			target: t
		});
	}
	connectedCallback() {
		this.#z(), this.#l ??= ks(this.getAttribute("auth-mode")), this.#a ||= (this.#i = Ts(this), !0);
		let e = this.#i;
		if (e !== void 0) {
			this.#r = e({
				element: this,
				shadowRoot: this.#e,
				container: this.#t,
				mode: this.#l,
				locale: this.getAttribute("locale") ?? "en-SG",
				initialTarget: this.#f,
				baseUrl: this.getAttribute("api-base") ?? "/uam/v1"
			}), this.#r.mount(), this.#B();
			return;
		}
		let t = new yt({
			baseUrl: this.getAttribute("api-base") ?? "/uam/v1",
			fetch: globalThis.fetch.bind(globalThis),
			onSessionExpired: (e) => {
				this.#H(t, e);
			},
			onUnrecoverableError: (e) => {
				this.#U(t, e);
			},
			renewalLeadMs: 18e4,
			onRenewalDue: () => {
				this.#c?.requestRenewal();
			}
		}), n = new bs({
			client: t,
			onHostTokenRequested: (e) => {
				Nr(this, "uam:host-token-requested", {
					reasonCode: e,
					...this.#l === "standalone" && this.#y !== null ? { demoAccountId: this.#y } : {}
				});
			},
			onHostTokenTimeout: (e, t) => {
				this.#T = !1, this.#K(Qr, t ? "renewal-failed" : "failed"), this.#G(Qr);
			}
		});
		this.#s = t, this.#c = n, this.#n ??= (0, l.createRoot)(this.#t);
		let r = this.#u;
		this.#u = void 0, r === void 0 ? this.#l === "embedded" ? (this.#$("awaiting-token"), n.requestInitial()) : (this.#$("idle"), this.#J()) : this.#V(t, r);
	}
	disconnectedCallback() {
		if (Ts(this), this.#o.clear(), this.#r !== void 0) {
			try {
				this.#r.destroy();
			} finally {
				this.#r = void 0;
			}
			return;
		}
		this.#Q();
		let e = this.#s;
		this.#s = void 0, this.#c?.clear(), this.#c = void 0, this.#Y(), e?.clearSession(), this.#h = "idle", this.#g = void 0, this.#X({
			type: "reset",
			target: this.#p.target
		}, !1), this.#n?.unmount(), this.#n = void 0;
	}
	#z() {
		let e = this, t = (t) => {
			if (!Object.hasOwn(this, t)) return;
			let n = e[t];
			return Reflect.deleteProperty(this, t), { value: n };
		}, n = t("initialTarget");
		n !== void 0 && (this.initialTarget = n.value);
		let r = t("demoAccounts");
		r !== void 0 && (this.demoAccounts = r.value);
		let i = t("hostToken");
		i !== void 0 && (this.hostToken = typeof i.value == "string" ? i.value : void 0);
	}
	#B() {
		let e = this.#r;
		e !== void 0 && this.#o.drain((t) => {
			e.acceptHostToken(t).catch(() => {});
		});
	}
	#V(e, t) {
		let n = this.#c?.acceptHostToken(t);
		if (n == null) return;
		let r = n.kind === "exchange" && this.#T;
		n.kind === "exchange" && (this.#T = !1);
		let i = this.#Q();
		n.kind === "exchange" && this.#$("exchanging"), n.result.then(({ accepted: t }) => {
			if (!t || !this.#Z(e, i)) return;
			let a = !this.#m;
			this.#m = !0, n.kind === "exchange" && (this.#E = r ? Date.now() : void 0), this.#b = null, this.#x = null, this.#g = void 0, this.#$("ready"), (n.kind === "exchange" || a) && Nr(this, "uam:ready", { page: this.#p.target.page });
		}).catch((t) => {
			if (!this.#Z(e, i)) return;
			let r = $r(t);
			this.#K(r, n.kind === "renewal" ? "renewal-failed" : "failed"), this.#w !== i && (t instanceof R ? this.#W(i, t) : (this.#w = i, this.#G(r)));
		});
	}
	#H(e, t) {
		if (e !== this.#s) return;
		let n = this.#c?.hasSession ?? !1;
		if (this.#c?.sessionExpired(), n && (this.#Q(), this.#S += 1, this.#w = this.#C, this.#g = void 0, this.#l === "standalone" ? this.#q("session-ended") : this.#X({
			type: "reset",
			target: this.#p.target
		}, !1), this.#$("expired"), Nr(this, "uam:session-expired", {}), this.#l === "embedded")) {
			let e = t === "unauthorized" && this.#E !== void 0 && Date.now() - this.#E < Os;
			if (this.#E = void 0, e) {
				this.#K(Qr, "failed");
				return;
			}
			this.#$("awaiting-token"), this.#T = !0, this.#c?.requestRecovery() !== !0 && (this.#T = !1);
		}
	}
	#U(e, t) {
		e === this.#s && this.#W(this.#C, t);
	}
	#W(e, t) {
		this.#w = e;
		let n = $r(t);
		if (n.reasonCode === "NO_ACCESS_ASSIGNED") {
			Nr(this, "uam:access-denied", { reasonCode: "NO_ACCESS_ASSIGNED" });
			return;
		}
		this.#G(n);
	}
	#G(e) {
		Nr(this, "uam:error", {
			reasonCode: e.reasonCode,
			retryable: e.retryable,
			...e.correlationId === void 0 ? {} : { correlationId: e.correlationId }
		});
	}
	#K(e, t) {
		this.#g = e, this.#$(t);
	}
	#q(e = null) {
		this.#Y(), this.#m = !1, this.#X({
			type: "reset",
			target: jr
		}, !1), this.#y = null, this.#b = null, this.#x = e, this.#T = !1, this.#E = void 0;
	}
	#J() {
		this.#Y(), this.#l === "standalone" && this.#_ === null && this.#s !== void 0 && (this.#v = globalThis.setTimeout(() => {
			this.#v = void 0, this.#_ === null && this.#s !== void 0 && this.#y === null && (this.#K(Qr, "failed"), this.#G(Qr));
		}, Ds));
	}
	#Y() {
		this.#v !== void 0 && (globalThis.clearTimeout(this.#v), this.#v = void 0);
	}
	#X(e, t = !0) {
		let n = this.#p, r = Wr(n, e);
		if (r !== n && (this.#p = r, this.#ee(), !(!t || this.#h !== "ready" && this.#h !== "renewal-failed"))) for (let e of Gr(n, r)) switch (e.name) {
			case "uam:navigation-changed":
				Nr(this, e.name, e.detail);
				break;
			case "uam:dirty-state-changed":
				Nr(this, e.name, e.detail);
				break;
			case "uam:busy-state-changed": Nr(this, e.name, e.detail);
		}
	}
	#Z(e, t) {
		return e === this.#s && t === this.#C;
	}
	#Q() {
		return this.#C += 1, this.#C;
	}
	#$(e) {
		this.#h = e, this.#ee();
	}
	#ee() {
		this.#s !== void 0 && this.#n?.render((0, c.createElement)(ds, {
			status: this.#h,
			authMode: this.authMode,
			connectionIssue: this.#g,
			moduleSessionKey: this.#S,
			client: this.#s,
			locale: this.getAttribute("locale") ?? "en-SG",
			target: this.#p.target,
			navigate: this.#D,
			onDirtyChange: this.#M,
			onBusyChange: this.#N,
			onBulkSubmitted: this.#P,
			onBulkCompleted: this.#F,
			demoAccounts: this.#_,
			signingInDemoAccountId: this.#b,
			standaloneNotice: this.#x,
			containerElement: this,
			accountLabel: this.#y === null ? void 0 : this.#_?.find((e) => e.id === this.#y)?.label,
			leavePending: this.#p.pendingTarget !== null,
			busyNotice: this.#p.busyNotice,
			onSelectDemoAccount: this.#L,
			onNavigatePage: this.#O,
			onConfirmLeave: this.#k,
			onCancelLeave: this.#A,
			onDismissBusyNotice: this.#j,
			onRetryConnection: this.#I,
			onReturnToDemoLogin: this.#R
		}));
	}
}, js = "uam-bulk-update", Ms = "uam-customer-portal";
customElements.get("uam-bulk-update") === void 0 && customElements.define(js, Er), customElements.get("uam-customer-portal") === void 0 && customElements.define(Ms, As);
//#endregion
export { xr as DEFAULT_API_BASE, Ms as PORTAL_TAG, js as TAG, Er as UamBulkUpdateElement, As as UamCustomerPortalElement, Sr as emit };
