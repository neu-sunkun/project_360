package com.uobkh.workflowplatform.expressionsandbox;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import org.flowable.common.engine.api.delegate.FlowableFunctionDelegate;
import org.flowable.common.engine.api.variable.VariableContainer;
import org.flowable.common.engine.impl.el.DefaultExpressionManager;
import org.flowable.common.engine.impl.el.JsonNodeELResolver;
import org.flowable.common.engine.impl.identity.Authentication;
import org.flowable.common.engine.impl.tenant.CurrentTenant;
import org.flowable.common.engine.impl.persistence.deploy.DefaultDeploymentCache;
import org.flowable.common.engine.impl.javax.el.*;
import org.flowable.common.engine.impl.json.FlowableJsonNode;
import org.flowable.engine.impl.el.ProcessExpressionManager;
import org.flowable.engine.impl.el.ProcessVariableScopeELResolver;

/** One resolver chain for both engines: data access and explicitly named platform operations only. */
public final class SandboxExpressions {
    enum Use { METHOD, SERVICE, EXECUTION_LISTENER, TASK_LISTENER }
    private record BeanPolicy(Use use, Set<String> methods) { }
    private static final Map<String, BeanPolicy> PLATFORM = Map.ofEntries(
            Map.entry("externalTaskDelegate", new BeanPolicy(Use.SERVICE, Set.of())),
            Map.entry("internalActivityDelegate", new BeanPolicy(Use.SERVICE, Set.of())),
            Map.entry("decisionTaskDelegate", new BeanPolicy(Use.SERVICE, Set.of())),
            Map.entry("groupVotingTaskListener", new BeanPolicy(Use.TASK_LISTENER, Set.of())),
            Map.entry("reminderNotificationListener", new BeanPolicy(Use.EXECUTION_LISTENER, Set.of())),
            Map.entry("reminderStartListener", new BeanPolicy(Use.EXECUTION_LISTENER, Set.of())),
            Map.entry("reminderCancellationListener", new BeanPolicy(Use.EXECUTION_LISTENER, Set.of())),
            Map.entry("groupVoting", new BeanPolicy(Use.METHOD, Set.of("begin", "finished"))),
            Map.entry("reusableOverrides", new BeanPolicy(Use.METHOD, Set.of("forCall", "inputForCall"))),
            Map.entry("businessCalendarReminder", new BeanPolicy(Use.METHOD, Set.of("resolve"))));
    public static final Map<String, Set<String>> BEANS = PLATFORM.entrySet().stream().collect(
            java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, e -> e.getValue().methods()));
    static Set<String> references(Use use) {
        return PLATFORM.entrySet().stream().filter(e -> e.getValue().use() == use)
                .map(e -> "${" + e.getKey() + "}").collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    static final Set<String> STRING_METHODS = Set.of("startsWith", "endsWith", "contains", "equals", "equalsIgnoreCase",
            "isEmpty", "length", "toUpperCase", "toLowerCase", "trim");
    static final Set<String> COLLECTION_METHODS = Set.of("size", "isEmpty", "contains");
    static final Set<String> MAP_METHODS = Set.of("containsKey", "size", "isEmpty");
    private static final Set<Class<?>> SCALAR_CLASSES = Set.of(String.class, Boolean.class, Character.class,
            Byte.class, Short.class, Integer.class, Long.class, Float.class, Double.class,
            java.math.BigInteger.class);
    // Exact storage-owning JDK classes only; wrappers can delegate to custom implementations.
    private static final Set<Class<?>> DATA_CLASSES = Set.copyOf(Arrays.asList(ArrayList.class, LinkedList.class,
            Vector.class, Stack.class, HashSet.class, LinkedHashSet.class, TreeSet.class, ArrayDeque.class,
            PriorityQueue.class, HashMap.class, LinkedHashMap.class, TreeMap.class, Hashtable.class,
            IdentityHashMap.class, WeakHashMap.class, EnumMap.class, ConcurrentHashMap.class,
            java.util.concurrent.CopyOnWriteArrayList.class, java.util.concurrent.CopyOnWriteArraySet.class,
            List.of().getClass(), List.of(1).getClass(), List.of(1, 2, 3).getClass(),
            Set.of().getClass(), Set.of(1).getClass(), Set.of(1, 2, 3).getClass(),
            Map.of().getClass(), Map.of("x", 1).getClass(), Map.of("x", 1, "y", 2).getClass(),
            Arrays.asList(1).getClass(), Collections.emptyList().getClass(), Collections.singletonList(1).getClass(),
            Collections.emptySet().getClass(), Collections.singleton(1).getClass(),
            Collections.emptyMap().getClass(), Collections.singletonMap("x", 1).getClass()));

    private static final Class<?> SMALL_IMMUTABLE_SET = Set.of(1).getClass();
    private static final Class<?> SINGLETON_LIST = Collections.singletonList(1).getClass();

    private static final Set<Class<?>> JSON_CONTAINERS = Set.of(
            com.fasterxml.jackson.databind.node.ArrayNode.class, com.fasterxml.jackson.databind.node.ObjectNode.class,
            tools.jackson.databind.node.ArrayNode.class, tools.jackson.databind.node.ObjectNode.class);
    private static final Set<Class<?>> JSON_VALUES = Set.of(
            com.fasterxml.jackson.databind.node.TextNode.class, com.fasterxml.jackson.databind.node.BooleanNode.class,
            com.fasterxml.jackson.databind.node.NullNode.class, com.fasterxml.jackson.databind.node.MissingNode.class,
            com.fasterxml.jackson.databind.node.ShortNode.class, com.fasterxml.jackson.databind.node.IntNode.class,
            com.fasterxml.jackson.databind.node.LongNode.class, com.fasterxml.jackson.databind.node.BigIntegerNode.class,
            com.fasterxml.jackson.databind.node.FloatNode.class, com.fasterxml.jackson.databind.node.DoubleNode.class,
            com.fasterxml.jackson.databind.node.DecimalNode.class, com.fasterxml.jackson.databind.node.BinaryNode.class,
            tools.jackson.databind.node.StringNode.class, tools.jackson.databind.node.BooleanNode.class,
            tools.jackson.databind.node.NullNode.class, tools.jackson.databind.node.MissingNode.class,
            tools.jackson.databind.node.ShortNode.class,
            tools.jackson.databind.node.IntNode.class, tools.jackson.databind.node.LongNode.class,
            tools.jackson.databind.node.BigIntegerNode.class,
            tools.jackson.databind.node.FloatNode.class, tools.jackson.databind.node.DoubleNode.class,
            tools.jackson.databind.node.DecimalNode.class, tools.jackson.databind.node.BinaryNode.class);

    private SandboxExpressions() { }

    public static ProcessExpressionManager process(Function<String, Object> beans) {
        Resolver resolver = new Resolver(beans, true);
        var manager = new ProcessExpressionManager(Map.of()) {
            @Override protected List<ELResolver> createDefaultElResolvers() { return List.of(resolver); }
            @Override public void setFunctionDelegates(List<FlowableFunctionDelegate> delegates) {
                super.setFunctionDelegates(List.of());
            }
        };
        manager.setExpressionCache(new DefaultDeploymentCache<>(4096));
        manager.setExpressionTextLengthCacheLimit(-1);
        return manager;
    }

    public static DefaultExpressionManager decision() {
        Resolver resolver = new Resolver(name -> null, false);
        var manager = new DefaultExpressionManager(Map.of()) {
            @Override protected List<ELResolver> createDefaultElResolvers() { return List.of(resolver); }
            @Override public void setFunctionDelegates(List<FlowableFunctionDelegate> delegates) {
                // Functions bypass ELResolver.invoke; permit only the five reviewed OSS DMN delegates.
                Set<Class<?>> allowed = Set.of(
                        org.flowable.dmn.engine.impl.el.FlowableToDateFunctionDelegate.class,
                        org.flowable.dmn.engine.impl.el.FlowableAddDateFunctionDelegate.class,
                        org.flowable.dmn.engine.impl.el.FlowableSubtractDateFunctionDelegate.class,
                        org.flowable.dmn.engine.impl.el.FlowableCurrentDateFunctionDelegate.class,
                        org.flowable.dmn.engine.impl.el.CollectionsFunctionDelegate.class);
                super.setFunctionDelegates(delegates == null ? List.of()
                        : delegates.stream().filter(d -> allowed.contains(d.getClass())).toList());
            }
        };
        manager.setExpressionCache(new DefaultDeploymentCache<>(4096));
        manager.setExpressionTextLengthCacheLimit(-1);
        return manager;
    }

    private static final class Resolver extends ELResolver {
        private final Function<String, Object> beans;
        private final boolean process;
        private final Map<String, Object> resolvedBeans = new ConcurrentHashMap<>();
        private final ELResolver list = new ListELResolver(true);
        private final ELResolver array = new ArrayELResolver(true);
        private final ELResolver json = new JsonNodeELResolver(true) {
            @Override protected FlowableJsonNode getResultNode(FlowableJsonNode base, Object property, ELContext context) {
                var child = super.getResultNode(base, property, context);
                if (child != null) {
                    Class<?> type = child.getImplementationValue().getClass();
                    if (!JSON_CONTAINERS.contains(type) && !JSON_VALUES.contains(type))
                        throw SandboxRefusal.expression(context, "property", "non-data-json-node");
                }
                return child;
            }
        };
        private final ELResolver beanMethods = new BeanELResolver(true);
        private final ELResolver execution = new ProcessVariableScopeELResolver();

        private Resolver(Function<String, Object> beans, boolean process) {
            this.beans = beans;
            this.process = process;
        }

        @Override public Object getValue(ELContext context, Object base, Object property) {
            context.setPropertyResolved(true);
            if (base == null && property instanceof String name) {
                if (name.equals("authenticatedUserId")) return Authentication.getAuthenticatedUserId();
                if (name.equals("currentTenantId")) return CurrentTenant.getTenantContext().getTenantId();
                if (name.equals("variableContainer")) throw SandboxRefusal.expression(context, "identifier", name);
                if (process && BEANS.containsKey(name)) return resolvedBeans.computeIfAbsent(name, beans);
                if (process && (name.equals("execution") || name.equals("task"))) {
                    context.setPropertyResolved(false);
                    Object value = execution.getValue(context, null, name);
                    if (context.isPropertyResolved() && value != null) return value;
                    throw SandboxRefusal.expression(context, "identifier", name);
                }
                VariableContainer variables = (VariableContainer) context.getContext(VariableContainer.class);
                if (variables != null && variables.hasVariable(name)) return variables.getVariable(name);
                throw SandboxRefusal.expression(context, "identifier", name);
            }
            // Never coerce arbitrary Java objects to property names (toString can itself run code).
            if (!(property instanceof String || property instanceof Number && scalar(property)))
                throw SandboxRefusal.expression(context, "property", "non-scalar key");
            boolean standard = base != null && DATA_CLASSES.contains(base.getClass());
            if (standard && base instanceof Map<?, ?> data && safeMapProbe(data, property))
                return data instanceof Hashtable<?, ?> ? tableEntry(data, property).map(Map.Entry::getValue).orElse(null)
                        : data.get(property);
            if ((standard && base instanceof List || base != null && base.getClass().isArray()) && property instanceof String index) {
                try { Integer.parseInt(index); }
                catch (NumberFormatException invalid) { throw SandboxRefusal.expression(context, "property", "invalid-index"); }
            }
            if (standard && base instanceof List) return list.getValue(context, base, property);
            if (base != null && base.getClass().isArray()) return array.getValue(context, base, property);
            if (base != null && JSON_CONTAINERS.contains(base.getClass())) return json.getValue(context, base, property);
            // Dynamic member names can contain variable values; diagnostics must never echo them.
            throw SandboxRefusal.expression(context, "property", "non-data-object");
        }

        @Override public Object invoke(ELContext context, Object base, Object method, Class<?>[] types, Object[] args) {
            if (method instanceof String name) {
                if (base != null && base.getClass() == String.class && STRING_METHODS.contains(name))
                    return stringMethod(context, (String) base, name, args);
                if (base != null && DATA_CLASSES.contains(base.getClass())) {
                    context.setPropertyResolved(true);
                    if (base instanceof Collection<?> data && COLLECTION_METHODS.contains(name)) {
                        if (args.length == 0 && name.equals("size")) return data.size();
                        if (args.length == 0 && name.equals("isEmpty")) return data.isEmpty();
                        if (args.length == 1 && name.equals("contains") && scalar(args[0])
                                && (!(data instanceof SortedSet<?> sorted) || safeOrdering(sorted.comparator(), args[0]))
                                && safeSmallCollection(data)) return data.contains(args[0]);
                    }
                    if (base instanceof Map<?, ?> data && MAP_METHODS.contains(name)) {
                        if (args.length == 0 && name.equals("size")) return data.size();
                        if (args.length == 0 && name.equals("isEmpty")) return data.isEmpty();
                        if (args.length == 1 && name.equals("containsKey") && scalar(args[0]) && safeMapProbe(data, args[0]))
                            return data instanceof Hashtable<?, ?> ? tableEntry(data, args[0]).isPresent() : data.containsKey(args[0]);
                    }
                }
                for (var entry : resolvedBeans.entrySet()) {
                    if (base == entry.getValue() && BEANS.get(entry.getKey()).contains(name))
                        return beanMethods.invoke(context, base, name, types, args);
                }
            }
            throw SandboxRefusal.expression(context, "method", "not-allow-listed");
        }

        @Override public void setValue(ELContext c, Object b, Object p, Object v) {
            throw SandboxRefusal.expression(c, "write", "expression assignment");
        }
        @Override public boolean isReadOnly(ELContext c, Object b, Object p) { c.setPropertyResolved(true); return true; }
        @Override public Class<?> getType(ELContext c, Object b, Object p) { c.setPropertyResolved(true); return Object.class; }
        @Override public Class<?> getCommonPropertyType(ELContext c, Object b) { return Object.class; }
    }

    private static boolean safeMapProbe(Map<?, ?> data, Object probe) {
        return !(data instanceof SortedMap<?, ?> sorted) || safeOrdering(sorted.comparator(), probe);
    }

    private static boolean safeOrdering(Comparator<?> comparator, Object probe) {
        // BigInteger natural ordering can compare against extensible instances.
        return comparator == null && !(probe instanceof java.math.BigInteger);
    }

    private static boolean safeSmallCollection(Collection<?> data) {
        // JDK Set12 compares one stored element to the probe. These checks examine at most two values.
        return data.getClass() != SMALL_IMMUTABLE_SET && data.getClass() != SINGLETON_LIST
                || data.stream().allMatch(SandboxExpressions::scalar);
    }

    private static Optional<? extends Map.Entry<?, ?>> tableEntry(Map<?, ?> table, Object probe) {
        // Hashtable compares from the stored key. Search once using the trusted probe's equality instead.
        return table.entrySet().stream().filter(entry -> Objects.equals(probe, entry.getKey())).findFirst();
    }

    private static boolean scalar(Object value) {
        return value == null || value instanceof Enum<?> || SCALAR_CLASSES.contains(value.getClass());
    }

    private static Object stringMethod(ELContext context, String value, String name, Object[] args) {
        context.setPropertyResolved(true);
        if (args.length == 0) {
            switch (name) {
                case "isEmpty": return value.isEmpty();
                case "length": return value.length();
                case "toUpperCase": return value.toUpperCase();
                case "toLowerCase": return value.toLowerCase();
                case "trim": return value.trim();
            }
        }
        if (name.equals("equals") && args.length == 1 && scalar(args[0])) return value.equals(args[0]);
        if (name.equals("equalsIgnoreCase") && args.length == 1 && args[0] == null) return false;
        if (args.length >= 1 && args[0] instanceof String argument) {
            if (name.equals("startsWith") && args.length == 2 && args[1] != null
                    && Set.of(Byte.class, Short.class, Integer.class, Long.class).contains(args[1].getClass())) {
                long offset = ((Number) args[1]).longValue();
                if (offset >= Integer.MIN_VALUE && offset <= Integer.MAX_VALUE) return value.startsWith(argument, (int) offset);
            }
            if (args.length == 1) {
                switch (name) {
                    case "startsWith": return value.startsWith(argument);
                    case "endsWith": return value.endsWith(argument);
                    case "contains": return value.contains(argument);
                    case "equalsIgnoreCase": return value.equalsIgnoreCase(argument);
                }
            }
        }
        throw SandboxRefusal.expression(context, "method", "data-arguments-not-allow-listed");
    }
}
