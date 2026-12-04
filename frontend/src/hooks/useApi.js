import { useCallback, useEffect, useState } from "react";

/**
 * Charge une donnée de l'API et suit son état, sans course entre deux réponses.
 *
 * - `load(signal)` est appelé à chaque changement de `deps` (et à chaque `reload()`).
 * - Une réponse arrivée après un changement de `deps` est ignorée : la plus récente gagne
 *   toujours, même si les réponses reviennent dans le désordre.
 * - `loading` vaut vrai tant que la réponse des `deps` courants n'est pas arrivée ; la donnée
 *   précédente reste affichée pendant ce temps (pagination, filtres).
 * - Aucun `setState` synchrone dans l'effet : l'état ne change qu'à l'arrivée de la réponse.
 *
 * `deps` doit contenir des valeurs sérialisables (chaînes, nombres, booléens, null).
 */
export function useApi(load, deps = []) {
  const [nonce, setNonce] = useState(0);
  const key = JSON.stringify([deps, nonce]);
  const [state, setState] = useState({ key: null, data: undefined, error: null });

  useEffect(() => {
    const controller = new AbortController();
    let active = true;
    Promise.resolve()
      .then(() => load(controller.signal))
      .then(
        (data) => {
          if (active) setState({ key, data, error: null });
        },
        (error) => {
          if (active) setState((previous) => ({ key, data: previous.data, error }));
        },
      );
    return () => {
      active = false;
      controller.abort();
    };
    // `key` résume `deps` et `nonce` : `load` est relu à chaque changement de clé.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key]);

  const reload = useCallback(() => setNonce((value) => value + 1), []);

  return {
    data: state.data,
    error: state.error,
    loading: state.key !== key,
    reload,
  };
}
