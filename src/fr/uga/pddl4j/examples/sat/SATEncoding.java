package fr.uga.pddl4j.examples.sat;

import fr.uga.pddl4j.plan.Plan;
import fr.uga.pddl4j.plan.SequentialPlan;
import fr.uga.pddl4j.problem.Problem;
import fr.uga.pddl4j.problem.operator.Action;
import fr.uga.pddl4j.problem.operator.Condition;
import fr.uga.pddl4j.problem.operator.Effect;
import org.sat4j.core.Vec;
import org.sat4j.core.VecInt;
import org.sat4j.specs.IVecInt;

import java.util.ArrayList;
import java.util.List;

/**
 * Encoding of a planning problem into a SAT formula (CNF), and decoding of a
 * model of this formula into a plan.
 *
 * <p>
 * The formula for a plan of maximum size n must be satisfiable if and only if
 * there is a plan of at most n steps. Each fluent at each time step and each
 * action at each time step must be represented by a SAT variable.
 * </p>
 *
 * <p>
 * SAT4J reminders:
 * </p>
 * <ul>
 * <li>a variable is a strictly positive integer (1, 2, 3, ...): 0 is not a
 * valid variable;</li>
 * <li>a literal is a variable x (x is true) or its opposite -x (x is false);</li>
 * <li>a clause is an IVecInt: new VecInt(new int[] {x, -y, z}) means
 * (x OR NOT y OR z);</li>
 * <li>add a clause to the formula with: clauses.push(new VecInt(new int[] {...}));</li>
 * <li>a model returned by the solver is an int[] containing, for each variable
 * v, v if v is true and -v if v is false.</li>
 * </ul>
 *
 * <p>
 * See {@link Helpers} to know how to access the fluents, the actions, the
 * initial state and the goal of the problem.
 * </p>
 *
 * <p>
 * TODO (students): complete all the methods of this class.
 * </p>
 */
public class SATEncoding {

    /**
     * The problem to encode.
     */
    private final Problem problem;

    /**
     * For each fluent f, the indices of the actions that add f.
     */
    private final List<List<Integer>> adders;

    /**
     * For each fluent f, the indices of the actions that delete f (and do not add
     * it again, since deletions are applied before additions).
     */
    private final List<List<Integer>> deleters;

    /**
     * Creates the encoding of a problem.
     *
     * @param problem the problem to encode.
     */
    public SATEncoding(Problem problem) {
        this.problem = problem;

        // Compute once the actions that add / delete each fluent (used by the frame axioms)
        this.adders = new ArrayList<>();
        this.deleters = new ArrayList<>();
        for (int f = 0; f < nbFluents(); f++) {
            adders.add(new ArrayList<>());
            deleters.add(new ArrayList<>());
        }
        for (int a = 0; a < nbActions(); a++) {
            final Effect eff = problem.getActions().get(a).getUnconditionalEffect();
            for (int f : Helpers.getFluentIndices(eff.getPositiveFluents())) {
                adders.get(f).add(a);
            }
            for (int f : Helpers.getFluentIndices(eff.getNegativeFluents())) {
                if (!eff.getPositiveFluents().get(f)) {
                    deleters.get(f).add(a);
                }
            }
        }
    }

    // ==================================================================================
    // VARIABLES OF THE FORMULA
    // ==================================================================================

    /*
     * The variables are grouped by time step. Each step t occupies a block of
     * F + A consecutive variables (F = number of fluents, A = number of actions):
     * first the F fluents at step t, then the A actions executed at step t.
     * The last step n only contains fluents (no action is executed after the
     * last state). Variables start at 1 because 0 is not a valid SAT4J variable.
     *
     *   step 0: [fluents 1..F][actions F+1..F+A]
     *   step 1: [fluents ... ][actions ...     ]
     *   ...
     *   step n: [fluents ... ]
     */

    /**
     * Returns the number of fluents of the problem.
     *
     * @return the number of fluents.
     */
    private int nbFluents() {
        return problem.getFluents().size();
    }

    /**
     * Returns the number of actions of the problem.
     *
     * @return the number of actions.
     */
    private int nbActions() {
        return problem.getActions().size();
    }

    /**
     * Returns the SAT variable meaning "the fluent of index f is true at step t".
     *
     * @param f the index of the fluent in problem.getFluents().
     * @param t the time step (0 to sizePlan).
     * @return the SAT variable.
     */
    private int fluentVar(int f, int t) {
        return t * (nbFluents() + nbActions()) + f + 1;
    }

    /**
     * Returns the SAT variable meaning "the action of index a is executed at step
     * t", i.e. between the states t and t + 1.
     *
     * @param a the index of the action in problem.getActions().
     * @param t the time step (0 to sizePlan - 1).
     * @return the SAT variable.
     */
    private int actionVar(int a, int t) {
        return t * (nbFluents() + nbActions()) + nbFluents() + a + 1;
    }

    /**
     * Returns the number of variables of the formula for a plan of maximum size
     * sizePlan (used to initialize the SAT solver).
     *
     * @param sizePlan the maximum size of the plan.
     * @return the number of variables.
     */
    public int getNumberOfVariables(int sizePlan) {
        // sizePlan blocks of (fluents + actions), plus the fluents of the last state
        return sizePlan * (nbFluents() + nbActions()) + nbFluents();
    }

    // ==================================================================================
    // ENCODING
    // ==================================================================================

    /**
     * Encodes the initial state.
     *
     * @param clauses the formula to which the clauses are added.
     */
    private void encodeInitialState(Vec<IVecInt> clauses) {
        // The fluents of the initial state are true at step 0
        for (int f : Helpers.getFluentIndices(problem.getInitialState().getPositiveFluents())) {
            clauses.push(new VecInt(new int[] {fluentVar(f, 0)}));
        }
        // Closed world assumption: all the other fluents are false at step 0
        for (int f : Helpers.getFluentIndices(Helpers.getNegativeFluentsOfInitialState(problem))) {
            clauses.push(new VecInt(new int[] {-fluentVar(f, 0)}));
        }
    }

    /**
     * Encodes the goal.
     *
     * @param sizePlan the maximum size of the plan.
     * @param clauses  the formula to which the clauses are added.
     */
    private void encodeGoal(int sizePlan, Vec<IVecInt> clauses) {
        // The goal is partial: only the fluents it mentions are constrained at the
        // last step, the other fluents may take any value
        for (int f : Helpers.getFluentIndices(problem.getGoal().getPositiveFluents())) {
            clauses.push(new VecInt(new int[] {fluentVar(f, sizePlan)}));
        }
        for (int f : Helpers.getFluentIndices(problem.getGoal().getNegativeFluents())) {
            clauses.push(new VecInt(new int[] {-fluentVar(f, sizePlan)}));
        }
    }

    /**
     * Encodes the actions: their preconditions and their effects.
     *
     * @param sizePlan the maximum size of the plan.
     * @param clauses  the formula to which the clauses are added.
     */
    private void encodeActions(int sizePlan, Vec<IVecInt> clauses) {
        // a_t -> (preconditions at t) AND (effects at t + 1), written as one clause
        // (NOT a_t OR literal) for each precondition and each effect
        for (int t = 0; t < sizePlan; t++) {
            for (int a = 0; a < nbActions(); a++) {
                final Action action = problem.getActions().get(a);
                final int act = actionVar(a, t);
                final Condition pre = action.getPrecondition();
                final Effect eff = action.getUnconditionalEffect();

                for (int f : Helpers.getFluentIndices(pre.getPositiveFluents())) {
                    clauses.push(new VecInt(new int[] {-act, fluentVar(f, t)}));
                }
                for (int f : Helpers.getFluentIndices(pre.getNegativeFluents())) {
                    clauses.push(new VecInt(new int[] {-act, -fluentVar(f, t)}));
                }
                for (int f : Helpers.getFluentIndices(eff.getPositiveFluents())) {
                    clauses.push(new VecInt(new int[] {-act, fluentVar(f, t + 1)}));
                }
                for (int f : Helpers.getFluentIndices(eff.getNegativeFluents())) {
                    // PDDL semantics: deletions are applied before additions, so a
                    // fluent both deleted and added stays true
                    if (!eff.getPositiveFluents().get(f)) {
                        clauses.push(new VecInt(new int[] {-act, -fluentVar(f, t + 1)}));
                    }
                }
            }
        }
    }

    /**
     * Encodes the explanatory frame axioms: if a fluent changes its value between
     * two consecutive time steps, an action that can cause this change was
     * executed.
     *
     * @param sizePlan the maximum size of the plan.
     * @param clauses  the formula to which the clauses are added.
     */
    private void encodeFrameAxioms(int sizePlan, Vec<IVecInt> clauses) {
        for (int t = 0; t < sizePlan; t++) {
            for (int f = 0; f < nbFluents(); f++) {
                // NOT f_t AND f_t+1 -> OR of the actions adding f
                // i.e. (f_t OR NOT f_t+1 OR adder_1 OR adder_2 OR ...)
                final List<Integer> add = adders.get(f);
                final int[] becomesTrue = new int[add.size() + 2];
                becomesTrue[0] = fluentVar(f, t);
                becomesTrue[1] = -fluentVar(f, t + 1);
                for (int i = 0; i < add.size(); i++) {
                    becomesTrue[i + 2] = actionVar(add.get(i), t);
                }
                clauses.push(new VecInt(becomesTrue));

                // f_t AND NOT f_t+1 -> OR of the actions deleting f
                // i.e. (NOT f_t OR f_t+1 OR deleter_1 OR deleter_2 OR ...)
                final List<Integer> del = deleters.get(f);
                final int[] becomesFalse = new int[del.size() + 2];
                becomesFalse[0] = -fluentVar(f, t);
                becomesFalse[1] = fluentVar(f, t + 1);
                for (int i = 0; i < del.size(); i++) {
                    becomesFalse[i + 2] = actionVar(del.get(i), t);
                }
                clauses.push(new VecInt(becomesFalse));
            }
        }
    }

    /**
     * Encodes the mutual exclusion of the actions: at most one action is executed
     * at each time step.
     *
     * @param sizePlan the maximum size of the plan.
     * @param clauses  the formula to which the clauses are added.
     */
    private void encodeActionMutex(int sizePlan, Vec<IVecInt> clauses) {
        // For each pair of actions (a, b) with a < b: NOT a_t OR NOT b_t
        for (int t = 0; t < sizePlan; t++) {
            for (int a = 0; a < nbActions(); a++) {
                for (int b = a + 1; b < nbActions(); b++) {
                    clauses.push(new VecInt(new int[] {-actionVar(a, t), -actionVar(b, t)}));
                }
            }
        }
    }

    /**
     * Encodes the problem into a CNF formula that is satisfiable if and only if
     * there is a plan of at most sizePlan steps.
     *
     * @param sizePlan the maximum size of the plan.
     * @return the clauses of the formula.
     */
    public Vec<IVecInt> encode(int sizePlan) {
        Vec<IVecInt> clauses = new Vec<>();
        encodeInitialState(clauses);
        encodeGoal(sizePlan, clauses);
        encodeActions(sizePlan, clauses);
        encodeFrameAxioms(sizePlan, clauses);
        encodeActionMutex(sizePlan, clauses);
        return clauses;
    }

    // ==================================================================================
    // DECODING
    // ==================================================================================

    /**
     * Builds the plan from a model of the formula.
     * Use plan.add(timeStep, action) to add an action to the plan.
     *
     * @param model    the model returned by the SAT solver.
     * @param sizePlan the maximum size of the plan.
     * @return the plan.
     */
    public Plan decode(int[] model, int sizePlan) {
        Plan plan = new SequentialPlan();

        // Variables that are true in the model
        final boolean[] isTrue = new boolean[getNumberOfVariables(sizePlan) + 1];
        for (int literal : model) {
            if (literal > 0) {
                isTrue[literal] = true;
            }
        }

        // Steps in chronological order; a step may be empty (no action executed).
        // The action is appended at the end of the plan (index plan.size()) so that
        // empty steps do not leave gaps.
        for (int t = 0; t < sizePlan; t++) {
            for (int a = 0; a < nbActions(); a++) {
                if (isTrue[actionVar(a, t)]) {
                    plan.add(plan.size(), problem.getActions().get(a));
                }
            }
        }
        return plan;
    }
}
