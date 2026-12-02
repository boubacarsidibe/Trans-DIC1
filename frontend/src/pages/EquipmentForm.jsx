import { useState } from "react";
import {
  EQUIPMENT_STATUSES,
  EQUIPMENT_TYPES,
  validateEquipment,
} from "../api/equipment.js";
import { EQUIPMENT_STATUS, EQUIPMENT_TYPE } from "../ui/labels.js";

const EMPTY = {
  inventoryCode: "",
  name: "",
  managementAddress: "",
  type: "SERVER",
  status: "UNKNOWN",
  siteId: "",
  zone: "",
  macAddress: "",
};

const inputClass = "mt-1 w-full rounded-lg bg-slate-900 p-2 text-white";

function Field({ label, error, children }) {
  return (
    <label className="block text-sm text-slate-300">
      {label}
      {children}
      {error && (
        <span role="alert" className="mt-1 block text-red-300">
          {error}
        </span>
      )}
    </label>
  );
}

function EquipmentForm({ initial, sites, onSubmit, onCancel, submitting }) {
  const [values, setValues] = useState({
    ...EMPTY,
    siteId: sites[0]?.id ?? "",
    ...initial,
    zone: initial?.zone ?? "",
    macAddress: initial?.macAddress ?? "",
  });
  const [errors, setErrors] = useState({});

  const bind = (field) => ({
    value: values[field],
    onChange: (e) => setValues({ ...values, [field]: e.target.value }),
  });

  function submit(event) {
    event.preventDefault();
    const found = validateEquipment(values);
    setErrors(found);
    if (Object.keys(found).length > 0) return;
    onSubmit({
      ...values,
      inventoryCode: values.inventoryCode.trim(),
      name: values.name.trim(),
      managementAddress: values.managementAddress.trim(),
      zone: values.zone.trim() || null,
      macAddress: values.macAddress.trim() || null,
    });
  }

  return (
    <form
      noValidate
      onSubmit={submit}
      aria-label={initial ? "Modifier l'équipement" : "Ajouter un équipement"}
      className="panel form-grid mt-5 sm:grid-cols-2"
    >
      <Field label="Code d'inventaire" error={errors.inventoryCode}>
        <input {...bind("inventoryCode")} className={inputClass} />
      </Field>
      <Field label="Nom" error={errors.name}>
        <input {...bind("name")} className={inputClass} />
      </Field>
      <Field label="Adresse de gestion" error={errors.managementAddress}>
        <input {...bind("managementAddress")} className={inputClass} />
      </Field>
      <Field label="Site" error={errors.siteId}>
        <select {...bind("siteId")} className={inputClass}>
          <option value="">— Choisir —</option>
          {sites.map((s) => (
            <option key={s.id} value={s.id}>
              {s.name}
            </option>
          ))}
        </select>
      </Field>
      <Field label="Type" error={errors.type}>
        <select {...bind("type")} className={inputClass}>
          {EQUIPMENT_TYPES.map((t) => (
            <option key={t} value={t}>
              {EQUIPMENT_TYPE[t] ?? t}
            </option>
          ))}
        </select>
      </Field>
      <Field label="Statut" error={errors.status}>
        <select {...bind("status")} className={inputClass}>
          {EQUIPMENT_STATUSES.map((s) => (
            <option key={s} value={s}>
              {EQUIPMENT_STATUS[s] ?? s}
            </option>
          ))}
        </select>
      </Field>
      <Field label="Zone (salle, bâtiment)" error={errors.zone}>
        <input {...bind("zone")} placeholder="Bâtiment A, amphi 2" className={inputClass} />
      </Field>
      <Field label="Adresse MAC (facultative)" error={errors.macAddress}>
        <input {...bind("macAddress")} placeholder="aa:bb:cc:dd:ee:ff" className={inputClass} />
      </Field>
      <div className="flex gap-3 sm:col-span-2">
        <button
          type="submit"
          disabled={submitting}
          className="btn btn-primary"
        >
          {submitting ? "Enregistrement…" : "Enregistrer"}
        </button>
        <button
          type="button"
          onClick={onCancel}
          className="btn btn-secondary"
        >
          Annuler
        </button>
      </div>
    </form>
  );
}

export default EquipmentForm;
