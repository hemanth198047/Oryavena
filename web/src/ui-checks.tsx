export function Checks({ legend, name, options, selected = [] }: { legend: string; name: string; options: (string | [string, string])[]; selected?: string[] }) {
  return (
    <fieldset><legend>{legend}</legend>
      {options.map(o => {
        const [value, text] = Array.isArray(o) ? o : [o, o.charAt(0) + o.slice(1).toLowerCase().replace(/_/g, ' ')]
        return <label className="check" key={value}><input type="checkbox" name={name} value={value} defaultChecked={selected.includes(value)} />{text}</label>
      })}
    </fieldset>
  )
}
