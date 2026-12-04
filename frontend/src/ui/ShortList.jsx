import { Link, useInRouterContext, useLocation } from "react-router-dom";

export const SHORT_LIST_MAX = 3;

/** Lien « Voir tout » : garde l'adresse d'origine pour le bouton Retour de la page /liste. */
function SeeAll({ title, items }) {
  const location = useLocation();
  return (
    <Link to="/liste" state={{ title, items, back: `${location.pathname}${location.search}` }} className="short-list-more">
      Voir tout
    </Link>
  );
}

/**
 * Liste en ligne non cliquable, réduite à ses premiers éléments. Au-delà, « Voir tout » ouvre
 * la page /liste, qui reçoit la liste complète par l'état de navigation (aucun appel réseau).
 */
function ShortList({ items, title, max = SHORT_LIST_MAX, separator = ", ", empty = "—" }) {
  const inRouter = useInRouterContext();
  const list = (items ?? []).filter((item) => item != null && item !== "").map(String);
  if (list.length === 0) return <>{empty}</>;
  if (list.length <= max) return <>{list.join(separator)}</>;
  const rest = list.length - max;
  return (
    <>
      {list.slice(0, max).join(separator)}
      {` et ${rest} autre${rest > 1 ? "s" : ""}`}
      {inRouter && (
        <>
          {" "}
          <SeeAll title={title} items={list} />
        </>
      )}
    </>
  );
}

export default ShortList;
