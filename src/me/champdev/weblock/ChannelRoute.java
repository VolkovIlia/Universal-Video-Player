package me.champdev.weblock;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** A browser route records proven transitions, never a locator to execute on a different document. */
final class ChannelRoute {
    static final class Step {
        final ChannelData.Kind kind;
        final ChannelData.Interaction interaction;
        final String from, document, destination, id, label, value, input, mutation;

        Step(String from, String document, String destination, ChannelData.Operation action, String input, String mutation) {
            this.from = from;
            this.document = document;
            this.destination = destination;
            this.kind = action == null ? null : action.kind;
            interaction = action == null ? null : action.interaction;
            id = action == null ? null : action.id;
            label = action == null ? null : action.label;
            value = action == null ? null : action.value;
            this.input = input;
            this.mutation = mutation;
        }

        ChannelData.Operation resolve(ChannelData.Structure structure) {
            if (structure == null || destination != null || kind == null) return null;
            switch (kind) {
                case SEARCH: return sameControl(structure.search) ? structure.search : null;
                case PAGINATION: return sameControl(structure.pagination) ? structure.pagination : null;
                case CATEGORY: return resolve(structure.categories);
                case TAG: return resolve(structure.tags);
                case FILTER: case SORT: return resolve(structure.filters);
                default: return null;
            }
        }

        private ChannelData.Operation resolve(List<ChannelData.Operation> candidates) {
            for (ChannelData.Operation operation : candidates) {
                if (sameControl(operation)) return operation;
            }
            return null;
        }

        private boolean sameControl(ChannelData.Operation operation) {
            return operation != null && operation.kind == kind && operation.interaction == interaction &&
                Objects.equals(id, operation.id) && Objects.equals(value, operation.value) &&
                (kind == ChannelData.Kind.SEARCH || kind == ChannelData.Kind.PAGINATION || Objects.equals(label, operation.label));
        }

        boolean matches(String current, String key) {
            return Objects.equals(ChannelFeed.routeKey(document), ChannelFeed.routeKey(current)) &&
                Objects.equals(mutation, key);
        }
    }

    final String entry, origin;
    final List<Step> steps;
    String current;
    boolean replayActions;

    ChannelRoute(String entry, String origin) {
        this.entry = entry;
        this.origin = origin;
        current = entry;
        steps = new ArrayList<>();
    }

    private ChannelRoute(ChannelRoute route) {
        entry = route.entry;
        origin = route.origin;
        current = route.current;
        replayActions = route.replayActions;
        steps = new ArrayList<>(route.steps);
    }

    ChannelRoute snapshot() { return new ChannelRoute(this); }

    void confirm(String document, String target, ChannelData.Operation operation, String input, String mutation) {
        if (operation != null) {
            steps.add(new Step(current, document, target, operation, input, mutation));
            if (target == null) replayActions = true;
        }
        current = document;
    }

    String restart() { return replayActions ? entry : current; }
}
