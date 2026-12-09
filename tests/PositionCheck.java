package com.darkshadow.chessvision;

import java.util.Arrays;

public final class PositionCheck {
    private static long nodes(Position position, int depth) {
        if (depth == 0) return 1;
        long count = 0;
        for (Position.Move move : position.legal()) count += nodes(position.play(move), depth-1);
        return count;
    }

    private static Position advance(Position position, String from, String to) {
        for (Position.Move move : position.legal()) {
            if (Position.square(move.from).equals(from) && Position.square(move.to).equals(to))
                return position.play(move);
        }
        throw new AssertionError(from + " " + to);
    }

    public static void main(String[] args) {
        Position start = new Position(Position.START.toCharArray(), true, 15, -1);
        if (nodes(start, 4) != 197281) throw new AssertionError("Starting-position perft");
        Position actual = advance(advance(start,"e2","e4"),"c7","c5");
        Position tracked = start.follow(actual.cells);
        if (tracked == null || !tracked.white || tracked.ep != actual.ep
                || !Arrays.equals(tracked.cells,actual.cells)) throw new AssertionError("Two-move tracking");
        Position.Move suggestion = tracked.best();
        if (suggestion == null || tracked.legal().stream().noneMatch(
                move -> move.from == suggestion.from && move.to == suggestion.to && move.promotion == suggestion.promotion))
            throw new AssertionError("Legal suggestion");
        char[] endgame = new char[64];
        Arrays.fill(endgame,'.');
        endgame[7] = 'k'; endgame[21] = 'K'; endgame[22] = 'Q';
        Position mateInOne = new Position(endgame,true,0,-1);
        Position result = mateInOne.play(mateInOne.best());
        if (!result.legal().isEmpty() || !result.attacked(result.king(false),true))
            throw new AssertionError("The engine missed mate in one.");
        System.out.println("Perft, tracking, legal suggestion, and mate in one passed.");
    }
}
