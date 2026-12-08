/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.bar

import com.osfans.trime.ime.bar.InputBarStateMachine.BooleanKey.CandidateEmpty
import com.osfans.trime.ime.bar.InputBarStateMachine.State.Always
import com.osfans.trime.ime.bar.InputBarStateMachine.State.Candidate
import com.osfans.trime.ime.bar.InputBarStateMachine.State.Tab
import com.osfans.trime.util.BuildTransitionEvent
import com.osfans.trime.util.EventStateMachine
import com.osfans.trime.util.TransitionBuildBlock

object InputBarStateMachine {
    enum class State {
        Always,
        Candidate,
        Tab,

        // 自定义键盘的统一返回条（单开一条，不占 Tab 行的 external 槽）
        Custom,
    }

    enum class BooleanKey : EventStateMachine.BooleanStateKey {
        CandidateEmpty,
    }

    enum class TransitionEvent(
        val builder: TransitionBuildBlock<State, BooleanKey>,
    ) : EventStateMachine.TransitionEvent<State, BooleanKey> by BuildTransitionEvent(builder) {
        CandidatesUpdated({
            from(Always) transitTo Candidate on (CandidateEmpty to false)
            from(Candidate) transitTo Always on (CandidateEmpty to true)
        }),
        PageWithBarShown({
            from(Always) transitTo Tab
            from(Candidate) transitTo Tab
            from(Custom) transitTo Tab
        }),
        CustomKeyboardShown({
            from(Always) transitTo Custom
            from(Candidate) transitTo Custom
        }),
        CustomKeyboardHidden({
            from(Custom) transitTo Candidate on (CandidateEmpty to false)
            from(Custom) transitTo Always
        }),
        PageHidden({
            // candidate state has higher priority so here it goes first
            from(Tab) transitTo Candidate on (CandidateEmpty to false)
            from(Tab) transitTo Always
        }),
    }

    fun new(block: (State) -> Unit) = EventStateMachine<State, TransitionEvent, BooleanKey>(
        initialState = Always,
        externalBooleanStates =
        mutableMapOf(
            CandidateEmpty to true,
        ),
    ).apply {
        onNewStateListener = block
    }
}
